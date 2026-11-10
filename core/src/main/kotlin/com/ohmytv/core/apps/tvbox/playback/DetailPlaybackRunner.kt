package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.device.DeviceCapabilities
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes
import com.ohmytv.core.playback.PlaybackErrorCode
import com.ohmytv.core.playback.PlaybackProgress
import com.ohmytv.core.playback.PlaybackRequest
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.core.playback.PlaybackStep
import com.ohmytv.core.playback.SourceAttempt
import com.ohmytv.core.playback.SourceSkipReason

/**
 * 在已经打开的详情页上完成选剧集、起播、确认和多信号黑屏判定。
 *
 * 返回结构化结果；只有可重试的失败（黑屏、无播放、VIP/登录/购买阻断）
 * 才会进入换源流程。
 */
internal class DetailPlaybackRunner(
    private val device: DeviceGateway,
    private val verifier: PlaybackVerifier,
) {

    suspend fun play(
        deadline: Long,
        initialObservation: Observation,
        initialDetail: PlaybackUiSnapshot,
        request: PlaybackRequest,
        capabilities: DeviceCapabilities,
        isActive: () -> Boolean,
        onProgress: suspend (PlaybackProgress) -> Unit,
        attemptedSources: List<SourceAttempt>,
        successSource: String?,
        cardNodeId: String?,
    ): DetailAttempt {
        var observation = initialObservation
        var detail = initialDetail
        var step = PlaybackStep.SELECTING_EPISODE
        val sourceName = SourceListParser.normalizeSourceName(detail.source) ?: request.cardSource
        val block = SourceBlockClassifier.classify(observation, sourceName)
        if (block != null) {
            return DetailAttempt.Failure(
                step = PlaybackStep.STARTING,
                errorCode = PlaybackErrorCode.SOURCE_BLOCKED,
                message = blockMessage(block.reason),
                suggestion = "已跳过该来源，不会自动登录或支付。",
                retryable = true,
                skipReason = block.reason,
                playerVisible = detail.playerVisible,
            )
        }

        val requestedEpisode = request.episode
        // 某些来源从快速搜索选中后会直接起播，此时跳过选剧集和按确认键。
        if (!detail.playerVisible) {
            val episodes = detail.episodes
            if (episodes.isEmpty()) {
                return DetailAttempt.Failure(
                    step = step,
                    errorCode = PlaybackErrorCode.EPISODE_NOT_FOUND,
                    message = "详情页没有可读的剧集列表",
                    suggestion = "请确认详情页已加载完成，或手动选择剧集后重试。",
                )
            }
            val episodeEntry = episodes.firstOrNull { it.index == requestedEpisode }
                ?: episodes.getOrNull(requestedEpisode - 1)
                ?: return DetailAttempt.Failure(
                    step = step,
                    errorCode = PlaybackErrorCode.EPISODE_NOT_FOUND,
                    message = "没有找到第 $requestedEpisode 集",
                    suggestion = "请确认剧集序号在可见列表中，或先翻到对应剧集后重试。",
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
                        attemptedSources = attemptedSources,
                    ),
                )
                ensureActive(isActive)
                val episodeTap = device.tap(
                    nodeId = episodeEntry.nodeId,
                    expectedText = episodeEntry.label,
                    expectedBounds = episodeEntry.bounds,
                )
                if (!episodeTap.success) {
                    return DetailAttempt.Failure(
                        step = step,
                        errorCode = PlaybackErrorCode.EPISODE_NOT_FOUND,
                        message = episodeTap.error ?: "选择剧集失败",
                        suggestion = "请在电视上手动选择剧集后重试。",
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
                    attemptedSources = attemptedSources,
                ),
            )
            if (!playbackAlreadyVisible(detail)) {
                ensureActive(isActive)
                // 盲按确认键前先检查焦点，避免默认焦点落在付费/登录按钮上。
                val focusBlock = focusedBlock(observation)
                if (focusBlock != null) {
                    return DetailAttempt.Failure(
                        step = step,
                        errorCode = PlaybackErrorCode.SOURCE_BLOCKED,
                        message = blockMessage(focusBlock.reason),
                        suggestion = "焦点在付费或登录控件上，已停止操作。",
                        retryable = true,
                        skipReason = focusBlock.reason,
                        playerVisible = false,
                    )
                }
                val start = device.pressKey(Key.DPAD_CENTER)
                if (!start.success) {
                    return DetailAttempt.Failure(
                        step = step,
                        errorCode = PlaybackErrorCode.PLAYBACK_NOT_STARTED,
                        message = start.error ?: "起播按键失败",
                        suggestion = "请在电视上手动起播后重试。",
                        playerVisible = detail.playerVisible,
                    )
                }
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
                attemptedSources = attemptedSources,
            ),
        )
        val verification = verifier.verify(deadline, observation, capabilities, isActive)
        if (!verification.confirmed) {
            return DetailAttempt.Failure(
                step = step,
                errorCode = PlaybackErrorCode.PLAYBACK_NOT_STARTED,
                message = if (verification.skipReason == SourceSkipReason.BLACK_SCREEN) {
                    "播放器已出现但画面为黑屏，未能确认起播成功"
                } else {
                    "未能确认节目已开始播放"
                },
                suggestion = "请检查电视画面；如果黑屏，请换一个来源后重试。",
                mediaState = verification.mediaState,
                retryable = verification.skipReason != null,
                skipReason = verification.skipReason,
                playerVisible = verification.playerSeen,
            )
        }

        val redactedSuccessSource = successSource?.let {
            SensitiveTextRedactor.redact(it) ?: it
        }
        val allAttempts = if (redactedSuccessSource != null) {
            attemptedSources + SourceAttempt(source = redactedSuccessSource, success = true)
        } else {
            attemptedSources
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
                attemptedSources = allAttempts,
                finalSource = redactedSuccessSource,
            ),
        )

        var fullscreen = verification.snapshot.fullscreen
        val warnings = mutableListOf<String>()
        var finalSnapshot = verification.snapshot
        if (request.fullscreen && !fullscreen) {
            step = PlaybackStep.FULLSCREEN
            onProgress(
                PlaybackProgress(
                    step = step,
                    message = "正在进入全屏",
                    title = finalSnapshot.title ?: detail.title,
                    episode = requestedEpisode,
                    mediaState = verification.mediaState,
                    attemptedSources = allAttempts,
                    finalSource = redactedSuccessSource,
                ),
            )
            val fullscreenOutcome = verifier.enterFullscreen(deadline, finalSnapshot, isActive)
            fullscreen = fullscreenOutcome.fullscreen
            finalSnapshot = fullscreenOutcome.snapshot
            if (!fullscreen) {
                warnings += "已起播，但未能确认全屏；可以在电视上点击预览窗进入全屏。"
            }
        }

        step = PlaybackStep.DONE
        val title = SensitiveTextRedactor.redact(
            finalSnapshot.title ?: detail.title ?: request.cardTitle,
        )
        val source = SensitiveTextRedactor.redact(
            finalSnapshot.source ?: detail.source ?: request.cardSource,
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
                attemptedSources = allAttempts,
                finalSource = redactedSuccessSource,
            ),
        )
        return DetailAttempt.Success(
            PlaybackResult(
                success = true,
                step = step,
                title = title,
                source = source,
                episode = requestedEpisode,
                mediaState = verification.mediaState,
                fullscreen = fullscreen,
                cardNodeId = cardNodeId,
                warnings = warnings,
                attemptedSources = allAttempts,
                finalSource = redactedSuccessSource,
            ),
        )
    }

    private fun blockMessage(reason: SourceSkipReason): String = when (reason) {
        SourceSkipReason.VIP_REQUIRED -> "当前来源需要 VIP 会员，已跳过"
        SourceSkipReason.LOGIN_REQUIRED -> "当前来源需要登录，已跳过"
        SourceSkipReason.PURCHASE_REQUIRED -> "当前来源需要购买或付费，已跳过"
        else -> "当前来源被提示阻断，已跳过"
    }

    private fun playbackAlreadyVisible(snapshot: PlaybackUiSnapshot): Boolean =
        snapshot.playerVisible

    /** 确认键可能激活当前焦点控件；焦点文本命中付费/登录时拒绝操作。 */
    private fun focusedBlock(observation: Observation): SourceBlock? {
        val focused = observation.flattenNodes().firstOrNull { it.focused } ?: return null
        val text = focused.displayText() ?: return null
        return SourceBlockClassifier.classifyTexts(
            listOf(SourceTextSignal(text = text, clickable = focused.clickable)),
        )
    }
}
