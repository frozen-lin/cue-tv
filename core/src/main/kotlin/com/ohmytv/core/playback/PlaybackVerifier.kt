package com.ohmytv.core.playback

import com.ohmytv.core.device.DeviceCapabilities
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.time.Clock
import kotlinx.coroutines.CancellationException

/** 起播确认结果。 */
internal data class PlaybackVerification(
    val confirmed: Boolean,
    val mediaState: MediaState,
    val snapshot: PlaybackUiSnapshot,
    val skipReason: SourceSkipReason?,
)

/** 全屏尝试结果。 */
internal data class FullscreenOutcome(
    val fullscreen: Boolean,
    val snapshot: PlaybackUiSnapshot,
)

/**
 * 起播确认与全屏尝试。
 *
 * 黑屏判定同时使用截图、UI 树和媒体状态三类信号；只有至少两个信号
 * 支持“黑屏/无播放”时才返回可换源的失败。Surface 渲染导致的截图黑屏
 * 会在媒体状态为播放中/已暂停时被排除。
 */
internal class PlaybackVerifier(
    private val device: DeviceGateway,
    private val clock: Clock,
    private val config: PlaybackConfig,
) {

    suspend fun verify(
        deadline: Long,
        initialObservation: Observation,
        capabilities: DeviceCapabilities,
        isActive: () -> Boolean,
    ): PlaybackVerification {
        var lastSnapshot = PlaybackUiParser.parse(initialObservation)
        var lastMedia = MediaState()
        var consecutiveErrors = 0
        var lastScreenshotBlack: Boolean? = null
        val verifyDeadline = minOf(deadline, now() + config.verifyTimeoutMs)

        while (now() < verifyDeadline) {
            if (capabilities.mediaState) {
                ensureActive(isActive)
                val media = try {
                    device.mediaState()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    MediaState()
                }
                lastMedia = media
                when (media.playbackState) {
                    PlaybackState.PLAYING,
                    PlaybackState.BUFFERING,
                    PlaybackState.PAUSED,
                    -> return PlaybackVerification(true, media, lastSnapshot, null)
                    else -> Unit
                }
            }

            ensureActive(isActive)
            val observation = device.observe()
            if (observation.error != null) {
                consecutiveErrors += 1
                if (consecutiveErrors >= config.maxConsecutiveObservationErrors) {
                    return PlaybackVerification(false, lastMedia, lastSnapshot, null)
                }
            } else {
                consecutiveErrors = 0
                lastSnapshot = PlaybackUiParser.parse(observation)
                if (lastSnapshot.playerVisible) {
                    when {
                        lastSnapshot.playerStateText?.contains("播放中") == true ||
                            lastSnapshot.playerStateText?.contains("缓冲") == true -> {
                            return PlaybackVerification(
                                true,
                                lastMedia.copy(playbackState = PlaybackState.PLAYING),
                                lastSnapshot,
                                null,
                            )
                        }

                        lastSnapshot.playerStateText?.contains("已暂停") == true -> {
                            return PlaybackVerification(
                                true,
                                lastMedia.copy(playbackState = PlaybackState.PAUSED),
                                lastSnapshot,
                                null,
                            )
                        }

                        else -> Unit
                    }
                }

                if (capabilities.screenshot) {
                    ensureActive(isActive)
                    val shot = try {
                        device.screenshot("确认起播画面")
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    }
                    if (shot != null && shot.error == null && shot.bytes != null) {
                        lastScreenshotBlack = shot.isBlack
                        if (!shot.isBlack) {
                            val state = if (lastMedia.playbackState == PlaybackState.UNKNOWN) {
                                PlaybackState.PLAYING
                            } else {
                                lastMedia.playbackState
                            }
                            return PlaybackVerification(
                                true,
                                lastMedia.copy(playbackState = state),
                                lastSnapshot,
                                null,
                            )
                        }
                    }
                }

                val mediaSignal = if (capabilities.mediaState) lastMedia.playbackState else null
                val assessment = PlaybackHealthJudge.assess(
                    screenshotBlack = lastScreenshotBlack,
                    uiHasContent = PlaybackHealthJudge.hasMeaningfulUi(
                        observation,
                        lastSnapshot.playerVisible,
                    ),
                    mediaState = mediaSignal,
                )
                if (assessment.failed) {
                    return PlaybackVerification(false, lastMedia, lastSnapshot, assessment.reason)
                }
                if (!capabilities.mediaState && !capabilities.screenshot &&
                    lastSnapshot.playerVisible
                ) {
                    // 没有媒体状态和截图能力时，播放器界面本身是唯一可用信号。
                    return PlaybackVerification(
                        true,
                        lastMedia.copy(playbackState = PlaybackState.PLAYING),
                        lastSnapshot,
                        null,
                    )
                }
            }
            clock.sleep(config.pollIntervalMs)
        }
        return PlaybackVerification(false, lastMedia, lastSnapshot, null)
    }

    suspend fun enterFullscreen(
        deadline: Long,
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

        val fullscreenDeadline = minOf(deadline, now() + config.fullscreenTimeoutMs)
        while (now() < fullscreenDeadline) {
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

    private fun now(): Long = clock.nowMillis()

    private fun ensureActive(isActive: () -> Boolean) {
        if (!isActive()) {
            throw CancellationException("播放控制权已失效")
        }
    }
}
