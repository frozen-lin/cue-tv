package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes
import com.ohmytv.core.search.SearchErrorCode
import com.ohmytv.core.playback.PlaybackConfig
import com.ohmytv.core.playback.PlaybackErrorCode
import com.ohmytv.core.playback.PlaybackOrchestratorPort
import com.ohmytv.core.playback.PlaybackProgress
import com.ohmytv.core.playback.PlaybackRequest
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.core.playback.PlaybackRunner
import com.ohmytv.core.playback.PlaybackStep
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.search.SearchOutcome
import com.ohmytv.core.apps.tvbox.search.SearchResultParser
import com.ohmytv.core.time.Clock
import kotlinx.coroutines.CancellationException

private const val MAX_KEYWORD_LENGTH = 100
private const val MAX_EPISODE_INDEX = 500
private const val MAX_TITLE_LENGTH = 300
private const val TARGET_APP_WAIT_MS = 4_000L
private const val MAX_QUICK_SEARCH_CLOSES = 2
private val NODE_ID_PATTERN = Regex("^\\d+(\\.\\d+){0,24}$")

/**
 * 确定性的起播编排：搜索/复用结果 -> 选卡片 -> 进详情 -> 选剧集 -> 起播 -> 观测媒体状态。
 *
 * 每一步都有超时和重试上限；起播失败或来源被阻断时，按顺序尝试快速搜索中的其他来源。
 * 所有对外文本都会脱敏，播放地址和运行时凭证不会进入结果。
 */
class PlaybackOrchestrator(
    private val device: DeviceGateway,
    private val searchGateway: SearchGateway?,
    private val clock: Clock,
    private val config: PlaybackConfig = PlaybackConfig(),
    /** 需要搜索时先确保目标影视应用在前台；为空表示不主动启动。 */
    private val targetPackageName: String? = null,
) : PlaybackOrchestratorPort, PlaybackRunner {

    private val fallbackController = SourceFallbackController(device, clock, config)
    private val verifier = PlaybackVerifier(device, clock, config)
    private val detailRunner = DetailPlaybackRunner(device, verifier)

    override suspend fun play(
        request: PlaybackRequest,
        cachedSearch: SearchOutcome?,
        /** 每次操作设备前调用；控制权被接管时返回 false，编排立即取消。 */
        isActive: () -> Boolean,
        onProgress: suspend (PlaybackProgress) -> Unit,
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
                val targetPath = normalized.cardNodeId
                    ?: SearchCardSelector.select(searchState.cards, normalized.keyword)?.nodeId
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
                    val awaited = awaitDetail(startedAt + config.overallTimeoutMs, isActive)
                    if (awaited == null) {
                        // 确认键可能落在详情页默认聚焦的“快速搜索”上，先关闭该页再继续。
                        val recovered = recoverFromQuickSearch(startedAt, isActive)
                            ?: return failure(
                                PlaybackErrorCode.DETAIL_NOT_REACHED,
                                "未能进入详情页",
                                "请确认搜索结果可以打开，或手动进入详情页后重试。",
                                step,
                            )
                        observation = recovered.first
                        detail = recovered.second
                    } else {
                        observation = awaited.first
                        detail = awaited.second
                    }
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

            val attempt = detailRunner.play(
                deadline = startedAt + config.overallTimeoutMs,
                initialObservation = observation,
                initialDetail = detail,
                request = normalized,
                capabilities = capabilities,
                isActive = isActive,
                onProgress = onProgress,
                attemptedSources = emptyList(),
                successSource = null,
                cardNodeId = selectedCardNodeId,
            )
            return when (attempt) {
                is DetailAttempt.Success -> attempt.result
                is DetailAttempt.Failure -> {
                    if (config.sourceFallbackEnabled && attempt.retryable) {
                        fallbackController.run(
                            fallbackStartedAt = now(),
                            currentObservation = observation,
                            currentDetail = detail,
                            currentSourceName = SourceListParser.normalizeSourceName(detail.source)
                                ?: normalized.cardSource,
                            initialOutcome = attempt.toOutcome(),
                            isActive = isActive,
                            onProgress = onProgress,
                            attemptPlay = { context ->
                                when (
                                    val result = detailRunner.play(
                                        deadline = context.deadline,
                                        initialObservation = context.observation,
                                        initialDetail = context.detail,
                                        request = normalized,
                                        capabilities = capabilities,
                                        isActive = isActive,
                                        onProgress = onProgress,
                                        attemptedSources = context.attemptedSources,
                                        successSource = context.sourceName,
                                        cardNodeId = selectedCardNodeId,
                                    )
                                ) {
                                    is DetailAttempt.Success -> SourcePlaybackOutcome.Success(result.result)
                                    is DetailAttempt.Failure -> result.toOutcome()
                                }
                            },
                        )
                    } else {
                        attempt.toResult()
                    }
                }
            }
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

    override suspend fun play(request: PlaybackRequest, isActive: () -> Boolean): PlaybackResult =
        play(request, cachedSearch = null, isActive = isActive, onProgress = {})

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
        val current = try {
            device.observe()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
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

    /**
     * 确认键误触详情页的“快速搜索”时会打开来源列表并弹出输入法。
     * 检测到快速搜索页后按返回键关闭，再继续等待详情页。
     */
    private suspend fun recoverFromQuickSearch(
        startedAt: Long,
        isActive: () -> Boolean,
    ): Pair<Observation, PlaybackUiSnapshot>? {
        repeat(MAX_QUICK_SEARCH_CLOSES) {
            ensureActive(isActive)
            val observation = runCatching { device.observe() }.getOrNull() ?: return null
            val snapshot = PlaybackUiParser.parse(observation)
            if (snapshot.detailVisible) {
                return observation to snapshot
            }
            if (!SourceListParser.parse(observation).found) {
                return null
            }
            // 第一次返回通常只收起输入法，第二次才关闭快速搜索页。
            device.pressKey(Key.BACK)
        }
        return awaitDetail(startedAt + config.overallTimeoutMs, isActive)
    }

    private suspend fun awaitDetail(
        deadline: Long,
        isActive: () -> Boolean,
    ): Pair<Observation, PlaybackUiSnapshot>? {
        val detailDeadline = minOf(deadline, now() + config.detailTimeoutMs)
        var consecutiveErrors = 0
        while (now() < detailDeadline) {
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
        return null
    }

    private fun now(): Long = clock.nowMillis()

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
}
