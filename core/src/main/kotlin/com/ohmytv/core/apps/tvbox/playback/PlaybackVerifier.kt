package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.device.DeviceCapabilities
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.Screenshot
import com.ohmytv.core.playback.PlaybackConfig
import com.ohmytv.core.playback.SourceSkipReason
import com.ohmytv.core.time.Clock
import kotlinx.coroutines.CancellationException

/** 黑屏判定需要连续命中的次数，避免瞬时黑屏误换源。 */
private const val MIN_CONSECUTIVE_FAILURES = 2

/** 最终黑屏判定前允许复用的截图最大年龄；超过则补拍一张。 */
private const val SCREENSHOT_FRESHNESS_MS: Long = 1_000L

/** 起播确认结果。 */
internal data class PlaybackVerification(
    val confirmed: Boolean,
    val mediaState: MediaState,
    val snapshot: PlaybackUiSnapshot,
    val skipReason: SourceSkipReason?,
    /** 确认过程中是否出现过播放器；换源时据此决定是否需要按返回键。 */
    val playerSeen: Boolean = false,
)

/** 全屏尝试结果。 */
internal data class FullscreenOutcome(
    val fullscreen: Boolean,
    val snapshot: PlaybackUiSnapshot,
)

/**
 * 起播确认与全屏尝试。
 *
 * 确认循环内同时使用截图、UI 树和媒体状态三类信号；只有至少两个信号
 * 支持“黑屏/无播放”时才提前判定失败。确认窗口结束时，如果播放器仍然
 * 可见且最后一次截图全黑，按黑屏处理以便上层换源——真实影视仓不注册
 * 媒体会话，正常起播只能靠非黑截图确认，超时仍全黑说明来源没有画面。
 * 媒体状态为播放中/已暂停时会在循环内提前确认成功，不会换源。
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
        var consecutiveFailures = 0
        var playerSeen = false
        var lastScreenshotBlack: Boolean? = null
        var lastScreenshotAtMs: Long? = null
        val verifyDeadline = minOf(deadline, now() + config.verifyTimeoutMs)

        while (now() < verifyDeadline) {
            ensureActive(isActive)
            val observation = device.observe()
            if (observation.error != null) {
                // UI dump 抖动时媒体状态仍可能可读，避免误判正在播放的源为失败。
                val media = readMediaState(capabilities, isActive)
                if (media != null) {
                    lastMedia = media
                    if (media.playbackState.isConfirmedPlayback()) {
                        return PlaybackVerification(true, media, lastSnapshot, null, playerSeen)
                    }
                }
                consecutiveErrors += 1
                if (consecutiveErrors >= config.maxConsecutiveObservationErrors) {
                    return PlaybackVerification(false, lastMedia, lastSnapshot, null, playerSeen)
                }
                clock.sleep(config.pollIntervalMs)
                continue
            }
            consecutiveErrors = 0
            lastSnapshot = PlaybackUiParser.parse(observation)
            if (lastSnapshot.playerVisible) {
                playerSeen = true
            } else {
                // 播放器消失后，之前的黑屏截图不再代表当前界面。
                lastScreenshotBlack = null
                lastScreenshotAtMs = null
            }

            // 起播后可能才弹出 VIP/登录/购买弹窗；只观测，绝不点击。
            // 播放页只认强动作短语，避免控制栏里的“会员”入口误触发换源。
            val block = SourceBlockClassifier.classifyPlaybackPage(observation)
            if (block != null) {
                return PlaybackVerification(false, lastMedia, lastSnapshot, block.reason, playerSeen)
            }

            if (capabilities.mediaState) {
                ensureActive(isActive)
                val media = readMediaState(capabilities, isActive) ?: lastMedia
                lastMedia = media
                if (media.playbackState.isConfirmedPlayback()) {
                    return PlaybackVerification(true, media, lastSnapshot, null)
                }
            }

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

            // 播放器出现后才截图，避免把加载页的瞬时黑屏当作失败证据。
            if (lastSnapshot.playerVisible && capabilities.screenshot &&
                screenshotDue(lastScreenshotAtMs)
            ) {
                val shot = captureScreenshot("确认起播画面", isActive)
                if (shot != null && shot.error == null && shot.bytes != null) {
                    lastScreenshotAtMs = now()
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
                // 需要连续多次命中，避免瞬时黑屏或加载抖动导致误换源。
                consecutiveFailures += 1
                if (consecutiveFailures >= MIN_CONSECUTIVE_FAILURES) {
                    return PlaybackVerification(
                        false,
                        lastMedia,
                        lastSnapshot,
                        assessment.reason,
                        playerSeen,
                    )
                }
            } else {
                consecutiveFailures = 0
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
            clock.sleep(config.pollIntervalMs)
        }
        // 真实影视仓不注册媒体会话，正常起播只能靠非黑截图确认。整段确认
        // 窗口内播放器一直可见但截图始终全黑，说明来源本身没有画面，按黑屏
        // 处理以便上层换源；媒体状态为播放中的情况已在循环内提前确认。
        // 播放器已消失时不能按黑屏换源，否则会让上层误按返回键。
        if (playerSeen && lastSnapshot.playerVisible && lastScreenshotBlack == true) {
            // 截图节流可能让最后一次截图早于判定时刻；补拍一张，避免用旧黑帧误换源。
            if (capabilities.screenshot && !screenshotFresh(lastScreenshotAtMs)) {
                val finalShot = captureScreenshot("确认最终画面", isActive)
                if (finalShot == null || finalShot.error != null || finalShot.bytes == null) {
                    // 补拍失败时不能沿用旧黑屏证据触发换源。
                    return PlaybackVerification(false, lastMedia, lastSnapshot, null, playerSeen)
                }
                if (!finalShot.isBlack) {
                    val state = if (lastMedia.playbackState == PlaybackState.UNKNOWN) {
                        PlaybackState.PLAYING
                    } else {
                        lastMedia.playbackState
                    }
                    return PlaybackVerification(
                        confirmed = true,
                        mediaState = lastMedia.copy(playbackState = state),
                        snapshot = lastSnapshot,
                        skipReason = null,
                        playerSeen = playerSeen,
                    )
                }
            }
            return PlaybackVerification(
                confirmed = false,
                mediaState = lastMedia,
                snapshot = lastSnapshot,
                skipReason = SourceSkipReason.BLACK_SCREEN,
                playerSeen = true,
            )
        }
        return PlaybackVerification(false, lastMedia, lastSnapshot, null, playerSeen)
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

    private suspend fun readMediaState(
        capabilities: DeviceCapabilities,
        isActive: () -> Boolean,
    ): MediaState? {
        if (!capabilities.mediaState) {
            return null
        }
        ensureActive(isActive)
        return try {
            device.mediaState()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            MediaState()
        }
    }

    private fun PlaybackState.isConfirmedPlayback(): Boolean = when (this) {
        PlaybackState.PLAYING,
        PlaybackState.BUFFERING,
        PlaybackState.PAUSED,
        -> true

        else -> false
    }

    private suspend fun captureScreenshot(
        reason: String,
        isActive: () -> Boolean,
    ): Screenshot? {
        ensureActive(isActive)
        return try {
            device.screenshot(reason)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    private fun screenshotDue(lastScreenshotAtMs: Long?): Boolean {
        if (lastScreenshotAtMs == null) {
            return true
        }
        val elapsed = now() - lastScreenshotAtMs
        return elapsed < 0 || elapsed >= config.screenshotIntervalMs
    }

    private fun screenshotFresh(lastScreenshotAtMs: Long?): Boolean {
        if (lastScreenshotAtMs == null) {
            return false
        }
        val elapsed = now() - lastScreenshotAtMs
        return elapsed in 0 until SCREENSHOT_FRESHNESS_MS
    }

    private fun now(): Long = clock.nowMillis()

    private fun ensureActive(isActive: () -> Boolean) {
        if (!isActive()) {
            throw CancellationException("播放控制权已失效")
        }
    }
}
