package com.ohmytv.core.playback

import com.ohmytv.core.device.DeviceCapabilities
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes
import com.ohmytv.core.search.SearchErrorCode
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.search.SearchOutcome
import com.ohmytv.core.search.SearchResultParser
import com.ohmytv.core.time.Clock
import kotlinx.coroutines.CancellationException

private const val MAX_KEYWORD_LENGTH = 100
private const val MAX_EPISODE_INDEX = 500
private const val MAX_TITLE_LENGTH = 300
private const val TARGET_APP_WAIT_MS = 4_000L
private val NODE_ID_PATTERN = Regex("^\\d+(\\.\\d+){0,24}$")

/**
 * 确定性的起播编排：搜索/复用结果 -> 选卡片 -> 进详情 -> 选剧集 -> 起播 -> 观测媒体状态。
 *
 * 每一步都有超时和重试上限；失败返回结构化错误，不无限重试。
 * 所有对外文本都会脱敏，播放地址和运行时凭证不会进入结果。
 */
class PlaybackOrchestrator(
    private val device: DeviceGateway,
    private val searchGateway: SearchGateway?,
    private val clock: Clock,
    private val config: PlaybackConfig = PlaybackConfig(),
    /** 需要搜索时先确保目标影视应用在前台；为空表示不主动启动。 */
    private val targetPackageName: String? = null,
) {

    suspend fun play(
        request: PlaybackRequest,
        cachedSearch: SearchOutcome? = null,
        /** 每次操作设备前调用；控制权被接管时返回 false，编排立即取消。 */
        isActive: () -> Boolean = { true },
        onProgress: suspend (PlaybackProgress) -> Unit = {},
    ): PlaybackResult {
        ensureActive(isActive)
        val startedAt = clock.nowMillis()
        val normalized = normalize(request)
            ?: return failure(
                PlaybackErrorCode.INVALID_REQUEST,
                "播放请求参数不合法",
                "请提供片名或选择一个搜索结果，并确认剧集序号有效。",
            )

        val status = runCatching { device.status() }.getOrNull()
        if (status == null || !status.available) {
            return failure(
                PlaybackErrorCode.DEVICE_UNAVAILABLE,
                status?.message ?: "没有可用的电视控制通道",
                "请启用无障碍服务，或安装并授权 Shizuku 后重试。",
            )
        }
        val capabilities = status.capabilities
        if (!capabilities.observe || !capabilities.tap || !capabilities.pressKey) {
            return failure(
                PlaybackErrorCode.DEVICE_UNAVAILABLE,
                "当前控制通道不支持播放编排",
                "请启用无障碍服务，或安装并授权 Shizuku 后重试。",
            )
        }

        var step = PlaybackStep.SEARCHING
        try {
            onProgress(PlaybackProgress(step = step, message = "正在搜索节目"))
            val cachedUsable = cachedSearch?.let { it.success && it.cards.isNotEmpty() } == true
            if (normalized.cardNodeId == null && !cachedUsable) {
                val launchError = ensureTargetApp(startedAt, isActive)
                if (launchError != null) {
                    return launchError
                }
            }
            val resolution = resolveCards(normalized, cachedSearch)
            if (resolution is CardResolution.Failed) {
                return failure(resolution.errorCode, resolution.message, resolution.suggestion, step)
            }
            resolution as CardResolution.Ready

            ensureActive(isActive)
            var observation = device.observe()
            var detail = PlaybackUiParser.parse(observation)
            var searchState = SearchResultParser.parse(observation)
            if (!detail.detailVisible && searchState.cards.isEmpty() &&
                resolution.keyword != null && !resolution.searchPerformed
            ) {
                // 缓存结果与当前界面不一致时只补一次搜索，避免无限重试。
                val retried = searchOnce(resolution.keyword)
                if (retried != null) {
                    return failure(retried.errorCode, retried.message, retried.suggestion, step)
                }
                ensureActive(isActive)
                observation = device.observe()
                detail = PlaybackUiParser.parse(observation)
                searchState = SearchResultParser.parse(observation)
            }

            var selectedCardNodeId: String? = normalized.cardNodeId
            if (!detail.detailVisible) {
                step = PlaybackStep.SELECTING_CARD
                onProgress(
                    PlaybackProgress(
                        step = step,
                        message = "正在选择搜索结果",
                        title = normalized.cardTitle,
                        source = normalized.cardSource,
                    ),
                )
                if (searchState.cards.isEmpty()) {
                    return failure(
                        PlaybackErrorCode.EMPTY_RESULT,
                        "搜索结果页没有可读卡片",
                        "请更换关键词，或确认影视仓停在搜索结果页后重试。",
                        step,
                    )
                }
                val targetPath = normalized.cardNodeId ?: searchState.cards.first().nodeId
                if (targetPath == null) {
                    return failure(PlaybackErrorCode.CARD_NOT_FOUND, "搜索结果缺少节点信息", null, step)
                }
                val card = searchState.cards.firstOrNull { it.nodeId == targetPath }
                if (card == null) {
                    return if (normalized.cardNodeId != null) {
                        failure(
                            PlaybackErrorCode.CARD_STALE,
                            "所选搜索结果已过期，请重新搜索",
                            "界面已经变化，请刷新搜索结果后重新选择。",
                            step,
                        )
                    } else {
                        failure(PlaybackErrorCode.CARD_NOT_FOUND, "没有找到可播放的搜索结果", null, step)
                    }
                }
                val node = observation.flattenNodes().firstOrNull { it.nodeId == targetPath }
                if (node == null) {
                    return if (normalized.cardNodeId != null) {
                        failure(
                            PlaybackErrorCode.CARD_STALE,
                            "所选搜索结果已过期，请重新搜索",
                            "界面已经变化，请刷新搜索结果后重新选择。",
                            step,
                        )
                    } else {
                        failure(PlaybackErrorCode.CARD_NOT_FOUND, "没有找到可播放的搜索结果", null, step)
                    }
                }

                ensureActive(isActive)
                val tap = device.tap(
                    nodeId = node.nodeId,
                    expectedText = node.displayText(),
                    expectedResourceId = node.resourceId,
                    expectedBounds = node.bounds,
                )
                if (!tap.success) {
                    return failure(
                        PlaybackErrorCode.CARD_NOT_FOUND,
                        tap.error ?: "点击搜索结果失败",
                        "请确认影视仓停在搜索结果页后重试。",
                        step,
                    )
                }
                selectedCardNodeId = node.nodeId

                step = PlaybackStep.OPENING_DETAIL
                onProgress(
                    PlaybackProgress(
                        step = step,
                        message = "正在进入详情页",
                        title = card.title,
                        source = card.source,
                    ),
                )
                if (expired(startedAt)) {
                    return timeout(step)
                }
                ensureActive(isActive)
                observation = device.observe()
                detail = PlaybackUiParser.parse(observation)
                if (!detail.detailVisible) {
                    // 真实影视仓第一次点击只聚焦，需要再按确认键。
                    ensureActive(isActive)
                    val center = device.pressKey(Key.DPAD_CENTER)
                    if (!center.success) {
                        return failure(
                            PlaybackErrorCode.DETAIL_NOT_REACHED,
                            center.error ?: "确认搜索结果失败",
                            "请手动打开详情页后重试。",
                            step,
                        )
                    }
                    val awaited = awaitDetail(startedAt, isActive)
                    if (awaited == null) {
                        return failure(
                            PlaybackErrorCode.DETAIL_NOT_REACHED,
                            "未能进入详情页",
                            "请确认搜索结果可以打开，或手动进入详情页后重试。",
                            step,
                        )
                    }
                    observation = awaited.first
                    detail = awaited.second
                }
            }

            if (!detail.detailVisible) {
                return failure(
                    PlaybackErrorCode.DETAIL_NOT_REACHED,
                    "未能进入详情页",
                    "请手动进入详情页后重试。",
                    step,
                )
            }

            val episodes = detail.episodes
            if (episodes.isEmpty()) {
                return failure(
                    PlaybackErrorCode.EPISODE_NOT_FOUND,
                    "详情页没有可读的剧集列表",
                    "请确认详情页已加载完成，或手动选择剧集后重试。",
                    step,
                )
            }
            val requestedEpisode = normalized.episode
            val episodeEntry = episodes.firstOrNull { it.index == requestedEpisode }
                ?: episodes.getOrNull(requestedEpisode - 1)
                ?: return failure(
                    PlaybackErrorCode.EPISODE_NOT_FOUND,
                    "没有找到第 $requestedEpisode 集",
                    "请确认剧集序号在可见列表中，或先翻到对应剧集后重试。",
                    step,
                )

            if (requestedEpisode > 1) {
                step = PlaybackStep.SELECTING_EPISODE
                onProgress(
                    PlaybackProgress(
                        step = step,
                        message = "正在选择第 $requestedEpisode 集",
                        title = detail.title,
                        source = detail.source,
                        episode = requestedEpisode,
                    ),
                )
                ensureActive(isActive)
                val episodeTap = device.tap(
                    nodeId = episodeEntry.nodeId,
                    expectedText = episodeEntry.label,
                    expectedBounds = episodeEntry.bounds,
                )
                if (!episodeTap.success) {
                    return failure(
                        PlaybackErrorCode.EPISODE_NOT_FOUND,
                        episodeTap.error ?: "选择剧集失败",
                        "请在电视上手动选择剧集后重试。",
                        step,
                    )
                }
                ensureActive(isActive)
                observation = device.observe()
                detail = PlaybackUiParser.parse(observation)
            }

            step = PlaybackStep.STARTING
            onProgress(
                PlaybackProgress(
                    step = step,
                    message = "正在起播第 $requestedEpisode 集",
                    title = detail.title,
                    source = detail.source,
                    episode = requestedEpisode,
                ),
            )
            if (!playbackAlreadyVisible(detail)) {
                ensureActive(isActive)
                val start = device.pressKey(Key.DPAD_CENTER)
                if (!start.success) {
                    return failure(
                        PlaybackErrorCode.PLAYBACK_NOT_STARTED,
                        start.error ?: "起播按键失败",
                        "请在电视上手动起播后重试。",
                        step,
                    )
                }
            }

            step = PlaybackStep.VERIFYING
            onProgress(
                PlaybackProgress(
                    step = step,
                    message = "正在确认播放状态",
                    title = detail.title,
                    source = detail.source,
                    episode = requestedEpisode,
                ),
            )
            val verification = verifyPlayback(startedAt, observation, capabilities, isActive)
            if (!verification.confirmed) {
                return failure(
                    PlaybackErrorCode.PLAYBACK_NOT_STARTED,
                    if (verification.blackSeen) {
                        "播放器已出现但画面为黑屏，未能确认起播成功"
                    } else {
                        "未能确认节目已开始播放"
                    },
                    "请检查电视画面；如果黑屏，请换一个来源后重试。",
                    step,
                    mediaState = verification.mediaState,
                )
            }

            step = PlaybackStep.PLAYING
            onProgress(
                PlaybackProgress(
                    step = step,
                    message = "已开始播放",
                    title = verification.snapshot.title ?: detail.title,
                    source = verification.snapshot.source ?: detail.source,
                    episode = requestedEpisode,
                    mediaState = verification.mediaState,
                    fullscreen = verification.snapshot.fullscreen,
                ),
            )

            var fullscreen = verification.snapshot.fullscreen
            val warnings = mutableListOf<String>()
            var finalSnapshot = verification.snapshot
            if (normalized.fullscreen && !fullscreen) {
                step = PlaybackStep.FULLSCREEN
                onProgress(
                    PlaybackProgress(
                        step = step,
                        message = "正在进入全屏",
                        title = finalSnapshot.title ?: detail.title,
                        episode = requestedEpisode,
                        mediaState = verification.mediaState,
                    ),
                )
                val fullscreenOutcome = enterFullscreen(startedAt, finalSnapshot, isActive)
                fullscreen = fullscreenOutcome.fullscreen
                finalSnapshot = fullscreenOutcome.snapshot
                if (!fullscreen) {
                    warnings += "已起播，但未能确认全屏；可以在电视上点击预览窗进入全屏。"
                }
            }

            step = PlaybackStep.DONE
            val title = SensitiveTextRedactor.redact(
                finalSnapshot.title ?: detail.title ?: normalized.cardTitle,
            )
            val source = SensitiveTextRedactor.redact(
                finalSnapshot.source ?: detail.source ?: normalized.cardSource,
            )
            onProgress(
                PlaybackProgress(
                    step = step,
                    message = "播放流程完成",
                    title = title,
                    source = source,
                    episode = requestedEpisode,
                    mediaState = verification.mediaState,
                    fullscreen = fullscreen,
                ),
            )
            return PlaybackResult(
                success = true,
                step = step,
                title = title,
                source = source,
                episode = requestedEpisode,
                mediaState = verification.mediaState,
                fullscreen = fullscreen,
                cardNodeId = selectedCardNodeId,
                warnings = warnings,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return failure(
                PlaybackErrorCode.INTERNAL_ERROR,
                "播放流程执行失败",
                "请稍后重试；如果反复失败，请检查电视端控制通道。",
                step,
            )
        }
    }

    private fun normalize(request: PlaybackRequest): PlaybackRequest? {
        val keyword = request.keyword?.trim()?.takeIf { it.isNotEmpty() }
        if (keyword != null) {
            if (keyword.length > MAX_KEYWORD_LENGTH || keyword.any { it.isISOControl() }) {
                return null
            }
        }
        val nodeId = request.cardNodeId?.trim()?.takeIf { it.isNotEmpty() }
        if (nodeId != null && !NODE_ID_PATTERN.matches(nodeId)) {
            return null
        }
        if (keyword == null && nodeId == null) {
            return null
        }
        if (request.episode !in 1..MAX_EPISODE_INDEX) {
            return null
        }
        if (request.cardTitle != null && request.cardTitle.length > MAX_TITLE_LENGTH) {
            return null
        }
        if (request.cardSource != null && request.cardSource.length > MAX_TITLE_LENGTH) {
            return null
        }
        return request.copy(keyword = keyword, cardNodeId = nodeId)
    }

    /**
     * 远程搜索接口不会把影视仓切到前台。搜索前先确认目标应用在前台，
     * 否则搜索结果页观测不到，会误判为空或超时。
     */
    private suspend fun ensureTargetApp(
        startedAt: Long,
        isActive: () -> Boolean,
    ): PlaybackResult? {
        val packageName = targetPackageName ?: return null
        ensureActive(isActive)
        val current = runCatching { device.observe() }.getOrNull()
        if (current?.packageName == packageName) {
            return null
        }
        ensureActive(isActive)
        val launch = device.launchApp(packageName)
        if (!launch.success) {
            return failure(
                PlaybackErrorCode.DEVICE_UNAVAILABLE,
                launch.error ?: "启动影视仓失败",
                "请确认影视仓已安装，或在电视上手动打开后重试。",
                PlaybackStep.SEARCHING,
            )
        }
        val deadline = minOf(
            startedAt + config.overallTimeoutMs,
            now() + TARGET_APP_WAIT_MS,
        )
        while (now() < deadline) {
            clock.sleep(config.pollIntervalMs)
            ensureActive(isActive)
            val observation = device.observe()
            if (observation.packageName == packageName) {
                break
            }
        }
        return null
    }

    private suspend fun resolveCards(
        request: PlaybackRequest,
        cachedSearch: SearchOutcome?,
    ): CardResolution {
        if (request.cardNodeId != null) {
            return CardResolution.Ready(keyword = request.keyword, searchPerformed = false)
        }
        val keyword = request.keyword ?: return CardResolution.Failed(
            PlaybackErrorCode.INVALID_REQUEST,
            "缺少片名或已选结果",
            "请输入片名后重试。",
        )
        if (cachedSearch != null && cachedSearch.success && cachedSearch.cards.isNotEmpty()) {
            return CardResolution.Ready(keyword = keyword, searchPerformed = false)
        }
        return searchOnce(keyword)
            ?: CardResolution.Ready(keyword = keyword, searchPerformed = true)
    }

    /** 执行一次搜索；失败时返回结构化错误，成功时返回 null。 */
    private suspend fun searchOnce(keyword: String): CardResolution.Failed? {
        val gateway = searchGateway ?: return CardResolution.Failed(
            PlaybackErrorCode.SEARCH_FAILED,
            "搜索服务未初始化",
            "请重新启动电视端应用后重试。",
        )
        val outcome = try {
            gateway.search(keyword)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return CardResolution.Failed(
                PlaybackErrorCode.SEARCH_FAILED,
                "搜索执行失败",
                "请确认影视仓正常运行后重试。",
            )
        }
        if (!outcome.success) {
            val empty = outcome.errorCode == SearchErrorCode.EMPTY_RESULT
            return CardResolution.Failed(
                if (empty) PlaybackErrorCode.EMPTY_RESULT else PlaybackErrorCode.SEARCH_FAILED,
                SensitiveTextRedactor.redact(outcome.message) ?: "搜索失败",
                SensitiveTextRedactor.redact(outcome.suggestion),
            )
        }
        if (outcome.cards.isEmpty()) {
            return CardResolution.Failed(
                PlaybackErrorCode.EMPTY_RESULT,
                "未找到相关结果",
                "请更换关键词后重试。",
            )
        }
        return null
    }

    private suspend fun awaitDetail(
        startedAt: Long,
        isActive: () -> Boolean,
    ): Pair<Observation, PlaybackUiSnapshot>? {
        val deadline = minOf(
            startedAt + config.overallTimeoutMs,
            clock.nowMillis() + config.detailTimeoutMs,
        )
        var consecutiveErrors = 0
        while (true) {
            if (expired(startedAt) || clock.nowMillis() >= deadline) {
                return null
            }
            clock.sleep(config.pollIntervalMs)
            ensureActive(isActive)
            val observation = device.observe()
            if (observation.error != null) {
                consecutiveErrors += 1
                if (consecutiveErrors >= config.maxConsecutiveObservationErrors) {
                    return null
                }
                continue
            }
            consecutiveErrors = 0
            val snapshot = PlaybackUiParser.parse(observation)
            if (snapshot.detailVisible) {
                return observation to snapshot
            }
        }
    }

    private suspend fun verifyPlayback(
        startedAt: Long,
        initialObservation: Observation,
        capabilities: DeviceCapabilities,
        isActive: () -> Boolean,
    ): Verification {
        var lastSnapshot = PlaybackUiParser.parse(initialObservation)
        var lastMedia = MediaState()
        var consecutiveErrors = 0
        var blackSeen = false
        val deadline = minOf(
            startedAt + config.overallTimeoutMs,
            clock.nowMillis() + config.verifyTimeoutMs,
        )

        while (true) {
            if (expired(startedAt) || clock.nowMillis() >= deadline) {
                return Verification(false, lastMedia, lastSnapshot, blackSeen)
            }
            if (capabilities.mediaState) {
                ensureActive(isActive)
                val media = runCatching { device.mediaState() }.getOrElse { MediaState() }
                lastMedia = media
                when (media.playbackState) {
                    PlaybackState.PLAYING,
                    PlaybackState.BUFFERING,
                    PlaybackState.PAUSED,
                    -> return Verification(true, media, lastSnapshot, blackSeen)
                    else -> Unit
                }
            }

            ensureActive(isActive)
            val observation = device.observe()
            if (observation.error != null) {
                consecutiveErrors += 1
                if (consecutiveErrors >= config.maxConsecutiveObservationErrors) {
                    return Verification(false, lastMedia, lastSnapshot, blackSeen)
                }
            } else {
                consecutiveErrors = 0
                lastSnapshot = PlaybackUiParser.parse(observation)
                if (lastSnapshot.playerVisible) {
                    when {
                        lastSnapshot.playerStateText?.contains("播放中") == true ||
                            lastSnapshot.playerStateText?.contains("缓冲") == true -> {
                            return Verification(
                                true,
                                lastMedia.copy(playbackState = PlaybackState.PLAYING),
                                lastSnapshot,
                                blackSeen,
                            )
                        }

                        lastSnapshot.playerStateText?.contains("已暂停") == true -> {
                            return Verification(
                                true,
                                lastMedia.copy(playbackState = PlaybackState.PAUSED),
                                lastSnapshot,
                                blackSeen,
                            )
                        }

                        lastSnapshot.playerStateText != null -> Unit
                        capabilities.screenshot -> {
                            ensureActive(isActive)
                            val shot = runCatching {
                                device.screenshot("确认起播画面")
                            }.getOrNull()
                            if (shot != null && shot.error == null &&
                                shot.bytes != null && !shot.isBlack
                            ) {
                                return Verification(
                                    true,
                                    lastMedia.copy(playbackState = PlaybackState.PLAYING),
                                    lastSnapshot,
                                    blackSeen,
                                )
                            }
                            if (shot?.isBlack == true) {
                                blackSeen = true
                            }
                        }

                        else -> {
                            // 没有媒体状态和截图能力时，播放器界面本身是唯一可用信号。
                            return Verification(
                                true,
                                lastMedia.copy(playbackState = PlaybackState.PLAYING),
                                lastSnapshot,
                                blackSeen,
                            )
                        }
                    }
                }
            }
            clock.sleep(config.pollIntervalMs)
        }
    }

    private suspend fun enterFullscreen(
        startedAt: Long,
        initialSnapshot: PlaybackUiSnapshot,
        isActive: () -> Boolean,
    ): FullscreenOutcome {
        var snapshot = initialSnapshot
        ensureActive(isActive)
        val fresh = device.observe()
        if (fresh.error == null) {
            snapshot = PlaybackUiParser.parse(fresh)
        }
        if (snapshot.fullscreen) {
            return FullscreenOutcome(true, snapshot)
        }

        val previewNodeId = snapshot.previewNodeId
        ensureActive(isActive)
        val action = if (previewNodeId != null) {
            device.tap(nodeId = previewNodeId)
        } else {
            device.pressKey(Key.DPAD_CENTER)
        }
        if (!action.success && previewNodeId != null) {
            ensureActive(isActive)
            device.pressKey(Key.DPAD_CENTER)
        }

        val deadline = minOf(
            startedAt + config.overallTimeoutMs,
            clock.nowMillis() + config.fullscreenTimeoutMs,
        )
        while (true) {
            if (expired(startedAt) || clock.nowMillis() >= deadline) {
                break
            }
            clock.sleep(config.pollIntervalMs)
            ensureActive(isActive)
            val observation = device.observe()
            if (observation.error == null) {
                snapshot = PlaybackUiParser.parse(observation)
                if (snapshot.fullscreen) {
                    return FullscreenOutcome(true, snapshot)
                }
            }
        }
        return FullscreenOutcome(false, snapshot)
    }

    private fun playbackAlreadyVisible(snapshot: PlaybackUiSnapshot): Boolean =
        snapshot.playerVisible

    private fun now(): Long = clock.nowMillis()

    /** 控制权被接管或连接断开时取消编排，避免旧连接继续操作电视。 */
    private fun ensureActive(isActive: () -> Boolean) {
        if (!isActive()) {
            throw CancellationException("播放控制权已失效")
        }
    }

    private fun expired(startedAt: Long): Boolean =
        now() - startedAt >= config.overallTimeoutMs

    private fun timeout(step: PlaybackStep): PlaybackResult = failure(
        PlaybackErrorCode.TIMEOUT,
        "播放流程超时",
        "请检查电视端控制通道后重试。",
        step,
    )

    private fun failure(
        errorCode: PlaybackErrorCode,
        message: String,
        suggestion: String?,
        step: PlaybackStep = PlaybackStep.SEARCHING,
        mediaState: MediaState = MediaState(),
    ): PlaybackResult = PlaybackResult(
        success = false,
        step = step,
        mediaState = mediaState,
        errorCode = errorCode,
        error = SensitiveTextRedactor.redact(message),
        suggestion = SensitiveTextRedactor.redact(suggestion),
    )

    private sealed interface CardResolution {
        data class Ready(val keyword: String?, val searchPerformed: Boolean) : CardResolution

        data class Failed(
            val errorCode: PlaybackErrorCode,
            val message: String,
            val suggestion: String?,
        ) : CardResolution
    }

    private data class Verification(
        val confirmed: Boolean,
        val mediaState: MediaState,
        val snapshot: PlaybackUiSnapshot,
        val blackSeen: Boolean,
    )

    private data class FullscreenOutcome(
        val fullscreen: Boolean,
        val snapshot: PlaybackUiSnapshot,
    )
}
