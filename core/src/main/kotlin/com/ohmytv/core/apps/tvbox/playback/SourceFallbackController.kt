package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.device.ActionResult
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes
import com.ohmytv.core.playback.PlaybackConfig
import com.ohmytv.core.playback.PlaybackErrorCode
import com.ohmytv.core.playback.PlaybackProgress
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.core.playback.PlaybackStep
import com.ohmytv.core.playback.SourceAttempt
import com.ohmytv.core.playback.SourceSkipReason
import com.ohmytv.core.time.Clock
import kotlinx.coroutines.CancellationException

/** 从播放页返回详情页时最多按几次返回键。 */
private const val MAX_BACK_PRESSES = 2

/** 每次返回后等待详情页的上限。 */
private const val BACK_WAIT_MS = 4_000L

/** 单个来源起播尝试的上下文。 */
internal data class SourceAttemptContext(
    val deadline: Long,
    val observation: Observation,
    val detail: PlaybackUiSnapshot,
    val sourceName: String,
    val attemptedSources: List<SourceAttempt>,
)

/** 单个来源起播尝试的结果。 */
internal sealed interface SourcePlaybackOutcome {
    data class Success(val result: PlaybackResult) : SourcePlaybackOutcome

    data class Failure(
        val reason: SourceSkipReason?,
        val message: String,
        val suggestion: String? = null,
        val mediaState: MediaState = MediaState(),
        val playerVisible: Boolean = false,
        val step: PlaybackStep = PlaybackStep.STARTING,
    ) : SourcePlaybackOutcome
}

/**
 * 有界的换源循环：打开快速搜索、按顺序选择未尝试来源、等待详情页重新加载，
 * 再把起播交给调用方。所有等待都有单源超时和总超时，控制权丢失时立即取消。
 */
internal class SourceFallbackController(
    private val device: DeviceGateway,
    private val clock: Clock,
    private val config: PlaybackConfig,
) {

    suspend fun run(
        fallbackStartedAt: Long,
        currentObservation: Observation,
        currentDetail: PlaybackUiSnapshot,
        currentSourceName: String?,
        initialOutcome: SourcePlaybackOutcome.Failure,
        isActive: () -> Boolean,
        onProgress: suspend (PlaybackProgress) -> Unit,
        attemptPlay: suspend (SourceAttemptContext) -> SourcePlaybackOutcome,
    ): PlaybackResult {
        val attempts = mutableListOf<SourceAttempt>()
        val attemptedKeys = mutableSetOf<String>()
        val initialName = normalizeName(currentSourceName ?: currentDetail.source) ?: "当前来源"
        attemptedKeys += nameKey(initialName)
        attempts += SourceAttempt(
            source = redactName(initialName),
            skipped = true,
            reason = initialOutcome.reason ?: SourceSkipReason.OTHER,
            message = SensitiveTextRedactor.redact(initialOutcome.message),
        )

        // 详情页没有快速搜索入口时保留原始失败，避免把“无法换源”误报成“所有来源失败”。
        if (currentDetail.quickSearchNodeId == null) {
            return originalFailure(initialOutcome, attempts)
        }

        val deadline = fallbackStartedAt + config.fallbackOverallTimeoutMs
        var lastObservation = currentObservation
        var lastDetail = currentDetail
        var playerVisible = initialOutcome.playerVisible
        var previousSource = normalizeName(currentDetail.source)
        // 初始来源算一次；预过滤的 VIP/登录来源只记录，不占用设备尝试次数。
        var deviceAttempts = 1

        onProgress(
            PlaybackProgress(
                step = PlaybackStep.SWITCHING_SOURCE,
                message = "当前来源不可用，正在尝试其他来源",
                source = redactName(initialName),
                attemptedSources = attempts.toList(),
            ),
        )

        while (deviceAttempts < config.maxSources && now() < deadline) {
            ensureActive(isActive)

            if (playerVisible) {
                val detailObservation = returnToDetail(deadline, isActive)
                    ?: return allFailed(attempts)
                lastObservation = detailObservation
                lastDetail = PlaybackUiParser.parse(detailObservation)
                playerVisible = false
            }

            val sourceListResult = loadSourceList(
                lastObservation = lastObservation,
                lastDetail = lastDetail,
                deadline = minOf(deadline, now() + config.sourceAttemptTimeoutMs),
                isActive = isActive,
            ) ?: return allFailed(attempts)
            val sourceList = sourceListResult.snapshot

            if (sourceList.emptyHint || sourceList.sources.isEmpty()) {
                return noUsableSource(attempts)
            }

            var chosen: SourceEntry? = null
            for (entry in sourceList.sources) {
                val key = nameKey(entry.name)
                if (key in attemptedKeys) {
                    continue
                }
                attemptedKeys += key
                val block = SourceBlockClassifier.classifySourceName(entry.name)
                if (block != null) {
                    attempts += SourceAttempt(
                        source = entry.name,
                        skipped = true,
                        reason = block.reason,
                        message = "来源名称包含 ${block.keyword}",
                    )
                    onProgress(
                        PlaybackProgress(
                            step = PlaybackStep.SWITCHING_SOURCE,
                            message = "已跳过来源：${entry.name}",
                            source = entry.name,
                            attemptedSources = attempts.toList(),
                        ),
                    )
                    continue
                }
                chosen = entry
                break
            }
            if (chosen == null) {
                break
            }
            deviceAttempts += 1

            onProgress(
                PlaybackProgress(
                    step = PlaybackStep.SWITCHING_SOURCE,
                    message = "正在尝试来源：${chosen.name}",
                    source = chosen.name,
                    attemptedSources = attempts.toList(),
                ),
            )

            val tap = tapSource(chosen, sourceListResult.observation, isActive)
            if (!tap.success) {
                attempts += SourceAttempt(
                    source = chosen.name,
                    skipped = true,
                    reason = SourceSkipReason.TAP_FAILED,
                    message = SensitiveTextRedactor.redact(tap.error) ?: "点击来源入口失败",
                )
                continue
            }

            val wait = awaitDetailForSource(
                deadline = minOf(deadline, now() + config.sourceAttemptTimeoutMs),
                expectedSource = chosen.name,
                previousSource = previousSource,
                isActive = isActive,
            )
            if (wait !is DetailWait.Ready) {
                val timedOut = wait as? DetailWait.TimedOut
                timedOut?.lastObservation?.let { last ->
                    lastObservation = last
                    val lastDetail = PlaybackUiParser.parse(last)
                    playerVisible = lastDetail.playerVisible
                    if (lastDetail.detailVisible) {
                        previousSource = normalizeName(lastDetail.source) ?: previousSource
                    }
                }
                val reason = if (timedOut?.sawDetail == true) {
                    SourceSkipReason.SOURCE_UNCHANGED
                } else {
                    SourceSkipReason.TIMEOUT
                }
                attempts += SourceAttempt(
                    source = chosen.name,
                    skipped = true,
                    reason = reason,
                    message = if (reason == SourceSkipReason.SOURCE_UNCHANGED) {
                        "详情页来源没有变化"
                    } else {
                        "等待详情页超时"
                    },
                )
                continue
            }

            lastObservation = wait.observation
            lastDetail = wait.detail
            previousSource = normalizeName(wait.detail.source) ?: previousSource
            playerVisible = wait.detail.playerVisible

            val outcome = attemptPlay(
                SourceAttemptContext(
                    deadline = minOf(deadline, now() + config.sourceAttemptTimeoutMs),
                    observation = wait.observation,
                    detail = wait.detail,
                    sourceName = chosen.name,
                    attemptedSources = attempts.toList(),
                ),
            )
            when (outcome) {
                is SourcePlaybackOutcome.Success -> return outcome.result
                is SourcePlaybackOutcome.Failure -> {
                    attempts += SourceAttempt(
                        source = chosen.name,
                        skipped = true,
                        reason = outcome.reason ?: SourceSkipReason.OTHER,
                        message = SensitiveTextRedactor.redact(outcome.message),
                    )
                    playerVisible = outcome.playerVisible
                    onProgress(
                        PlaybackProgress(
                            step = PlaybackStep.SWITCHING_SOURCE,
                            message = "来源 ${chosen.name} 不可用，继续换源",
                            source = chosen.name,
                            mediaState = outcome.mediaState,
                            attemptedSources = attempts.toList(),
                        ),
                    )
                }
            }
        }

        return allFailed(attempts)
    }

    private suspend fun loadSourceList(
        lastObservation: Observation,
        lastDetail: PlaybackUiSnapshot,
        deadline: Long,
        isActive: () -> Boolean,
    ): SourceListResult? {
        val existing = SourceListParser.parse(lastObservation)
        if (existing.found) {
            return SourceListResult(existing, lastObservation)
        }
        val quickSearchId = lastDetail.quickSearchNodeId ?: return null
        val quickSearchNode = lastObservation.flattenNodes()
            .firstOrNull { it.nodeId == quickSearchId }
            ?: return null
        val tap = tapNode(quickSearchNode, isActive)
        if (!tap.success) {
            return null
        }
        return awaitSourceList(deadline, isActive)
    }

    private suspend fun tapSource(
        entry: SourceEntry,
        observation: Observation,
        isActive: () -> Boolean,
    ): ActionResult {
        ensureActive(isActive)
        val node = observation.flattenNodes().firstOrNull { it.nodeId == entry.nodeId }
            ?: return ActionResult(false, "来源入口已过期")
        return tapNode(node, isActive)
    }

    private suspend fun tapNode(
        node: UiNode,
        isActive: () -> Boolean,
    ): ActionResult {
        ensureActive(isActive)
        return device.tap(
            nodeId = node.nodeId,
            expectedText = node.displayText(),
            expectedResourceId = node.resourceId,
            expectedBounds = node.bounds,
        )
    }

    private suspend fun awaitSourceList(
        deadline: Long,
        isActive: () -> Boolean,
    ): SourceListResult? {
        while (now() < deadline) {
            ensureActive(isActive)
            val observation = safeObserve(isActive)
            if (observation != null && observation.error == null) {
                val snapshot = SourceListParser.parse(observation)
                if (snapshot.found) {
                    return SourceListResult(snapshot, observation)
                }
            }
            clock.sleep(config.pollIntervalMs)
        }
        return null
    }

    /**
     * 从播放页返回详情页。全屏播放时第一次返回可能只退出全屏，
     * 因此最多按两次返回键，每次等待都有界。
     */
    private suspend fun returnToDetail(
        deadline: Long,
        isActive: () -> Boolean,
    ): Observation? {
        repeat(MAX_BACK_PRESSES) {
            ensureActive(isActive)
            device.pressKey(Key.BACK)
            val observation = awaitDetailPage(
                deadline = minOf(
                    deadline,
                    now() + minOf(config.sourceAttemptTimeoutMs, BACK_WAIT_MS),
                ),
                isActive = isActive,
            )
            if (observation != null) {
                return observation
            }
        }
        return null
    }

    private suspend fun awaitDetailPage(
        deadline: Long,
        isActive: () -> Boolean,
    ): Observation? {
        while (now() < deadline) {
            ensureActive(isActive)
            clock.sleep(config.pollIntervalMs)
            ensureActive(isActive)
            val observation = safeObserve(isActive) ?: continue
            val detail = PlaybackUiParser.parse(observation)
            if (detail.detailVisible && !detail.playerVisible) {
                return observation
            }
        }
        return null
    }

    private suspend fun awaitDetailForSource(
        deadline: Long,
        expectedSource: String,
        previousSource: String?,
        isActive: () -> Boolean,
    ): DetailWait {
        val expected = normalizeName(expectedSource)
        val previous = normalizeName(previousSource)
        var lastObservation: Observation? = null
        var sawDetail = false
        while (now() < deadline) {
            ensureActive(isActive)
            clock.sleep(config.pollIntervalMs)
            ensureActive(isActive)
            val observation = safeObserve(isActive) ?: continue
            val detail = PlaybackUiParser.parse(observation)
            if (detail.playerVisible) {
                // 有的来源点击后直接起播，不回到详情页；交给上层直接确认播放。
                return DetailWait.Ready(observation, detail)
            }
            if (!detail.detailVisible) {
                continue
            }
            sawDetail = true
            lastObservation = observation
            val source = normalizeName(detail.source)
            if (source != null && expected != null) {
                val matchesExpected = source.equals(expected, ignoreCase = true) ||
                    source.contains(expected, ignoreCase = true) ||
                    expected.contains(source, ignoreCase = true)
                val changed = previous == null || !source.equals(previous, ignoreCase = true)
                if (matchesExpected && changed) {
                    return DetailWait.Ready(observation, detail)
                }
            }
        }
        return DetailWait.TimedOut(lastObservation, sawDetail)
    }

    private suspend fun safeObserve(isActive: () -> Boolean): Observation? {
        ensureActive(isActive)
        return try {
            device.observe()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    private fun originalFailure(
        failure: SourcePlaybackOutcome.Failure,
        attempts: List<SourceAttempt>,
    ): PlaybackResult = PlaybackResult(
        success = false,
        step = failure.step,
        mediaState = failure.mediaState,
        errorCode = if (failure.reason.isBlockingReason()) {
            PlaybackErrorCode.SOURCE_BLOCKED
        } else {
            PlaybackErrorCode.PLAYBACK_NOT_STARTED
        },
        error = SensitiveTextRedactor.redact(failure.message),
        suggestion = SensitiveTextRedactor.redact(failure.suggestion),
        attemptedSources = attempts,
    )

    private fun SourceSkipReason?.isBlockingReason(): Boolean = when (this) {
        SourceSkipReason.VIP_REQUIRED,
        SourceSkipReason.LOGIN_REQUIRED,
        SourceSkipReason.PURCHASE_REQUIRED,
        -> true

        else -> false
    }

    private fun noUsableSource(attempts: List<SourceAttempt>): PlaybackResult = PlaybackResult(
        success = false,
        step = PlaybackStep.SWITCHING_SOURCE,
        errorCode = PlaybackErrorCode.NO_USABLE_SOURCE,
        error = "其他来源没有可用资源",
        suggestion = "可以尝试更换片名，或在电视上手动选择其他来源。",
        attemptedSources = attempts,
    )

    private fun allFailed(attempts: List<SourceAttempt>): PlaybackResult = PlaybackResult(
        success = false,
        step = PlaybackStep.SWITCHING_SOURCE,
        errorCode = PlaybackErrorCode.ALL_SOURCES_FAILED,
        error = "已尝试所有可用来源，均无法播放",
        suggestion = "请稍后重试，或在电视上手动选择其他来源。",
        attemptedSources = attempts,
    )

    private fun ensureActive(isActive: () -> Boolean) {
        if (!isActive()) {
            throw CancellationException("播放控制权已失效")
        }
    }

    private fun now(): Long = clock.nowMillis()

    private fun normalizeName(text: String?): String? = SourceListParser.normalizeSourceName(text)

    private fun nameKey(name: String): String = name.lowercase()

    private fun redactName(name: String): String =
        SensitiveTextRedactor.redact(name) ?: name

    private data class SourceListResult(
        val snapshot: SourceListSnapshot,
        val observation: Observation,
    )

    private sealed interface DetailWait {
        data class Ready(
            val observation: Observation,
            val detail: PlaybackUiSnapshot,
        ) : DetailWait

        data class TimedOut(
            val lastObservation: Observation?,
            val sawDetail: Boolean,
        ) : DetailWait
    }
}
