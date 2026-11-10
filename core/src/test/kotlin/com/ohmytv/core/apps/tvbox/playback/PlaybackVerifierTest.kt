package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.playback.SourceSkipReason

import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.Screenshot
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 起播确认在真实影视仓场景下的判定。
 *
 * 真实影视仓不注册媒体会话，媒体状态始终为 unknown；正常起播时依赖
 * 非黑截图确认。因此“播放器已出现但截图整段时间全黑”应视为来源黑屏，
 * 允许上层换源，而不是以不可换源的超时结束。
 */
internal class PlaybackVerifierTest : PlaybackSourceFallbackTestSupport() {

    private val blackScreenshot = Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = true)
    private val normalScreenshot = Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = false)

    @Test
    fun `播放器出现且截图持续全黑时判定为黑屏可换源`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(realDetailObservation(playerVisible = true)),
            screenshotResults = listOf(blackScreenshot),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.UNKNOWN)),
        )
        val verifier = PlaybackVerifier(device, FastClock(), fallbackConfig)

        val result = verifier.verify(
            deadline = Long.MAX_VALUE,
            initialObservation = realDetailObservation(playerVisible = true),
            capabilities = capabilities(),
            isActive = { true },
        )

        assertFalse(result.confirmed)
        assertTrue(result.playerSeen)
        assertEquals(SourceSkipReason.BLACK_SCREEN, result.skipReason)
    }

    @Test
    fun `播放器未出现时不截图也不判定黑屏`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(realDetailObservation(playerVisible = false)),
            screenshotResults = listOf(blackScreenshot),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.UNKNOWN)),
        )
        val verifier = PlaybackVerifier(device, FastClock(), fallbackConfig)

        val result = verifier.verify(
            deadline = Long.MAX_VALUE,
            initialObservation = realDetailObservation(playerVisible = false),
            capabilities = capabilities(),
            isActive = { true },
        )

        assertFalse(result.confirmed)
        assertNull(result.skipReason)
        assertTrue(device.actions.none { it is PlaybackDeviceAction.ScreenshotAction })
    }

    @Test
    fun `播放器出现后消失时不判定黑屏`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realDetailObservation(playerVisible = true),
                realDetailObservation(playerVisible = false),
            ),
            screenshotResults = listOf(blackScreenshot),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.UNKNOWN)),
        )
        val verifier = PlaybackVerifier(device, FastClock(), fallbackConfig)

        val result = verifier.verify(
            deadline = Long.MAX_VALUE,
            initialObservation = realDetailObservation(playerVisible = true),
            capabilities = capabilities(),
            isActive = { true },
        )

        assertFalse(result.confirmed)
        assertTrue(result.playerSeen)
        // 播放器已消失，残留的黑屏截图不能作为换源依据。
        assertNull(result.skipReason)
    }

    @Test
    fun `媒体状态播放中时不因截图全黑判定黑屏`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(realDetailObservation(playerVisible = true)),
            screenshotResults = listOf(blackScreenshot),
            // 第一次读不到播放状态并截到黑图，第二次确认正在播放。
            mediaStates = listOf(
                MediaState(playbackState = PlaybackState.UNKNOWN),
                MediaState(playbackState = PlaybackState.PLAYING),
            ),
        )
        val verifier = PlaybackVerifier(device, FastClock(), fallbackConfig)

        val result = verifier.verify(
            deadline = Long.MAX_VALUE,
            initialObservation = realDetailObservation(playerVisible = true),
            capabilities = capabilities(),
            isActive = { true },
        )

        assertTrue(result.confirmed)
        assertNull(result.skipReason)
        assertTrue(device.actions.any { it is PlaybackDeviceAction.ScreenshotAction })
    }

    @Test
    fun `截图按最小间隔节流`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(realDetailObservation(playerVisible = true)),
            screenshotResults = listOf(blackScreenshot),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.UNKNOWN)),
        )
        val config = fallbackConfig.copy(
            verifyTimeoutMs = 2_000L,
            pollIntervalMs = 400L,
            screenshotIntervalMs = 1_000L,
        )
        val verifier = PlaybackVerifier(device, FastClock(), config)

        verifier.verify(
            deadline = Long.MAX_VALUE,
            initialObservation = realDetailObservation(playerVisible = true),
            capabilities = capabilities(),
            isActive = { true },
        )

        assertEquals(2, device.actions.count { it is PlaybackDeviceAction.ScreenshotAction })
    }

    @Test
    fun `黑屏后转正常时补拍并确认起播`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(realDetailObservation(playerVisible = true)),
            screenshotResults = listOf(blackScreenshot, normalScreenshot),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.UNKNOWN)),
        )
        val config = fallbackConfig.copy(
            verifyTimeoutMs = 1_200L,
            pollIntervalMs = 400L,
            screenshotIntervalMs = 2_500L,
        )
        val verifier = PlaybackVerifier(device, FastClock(), config)

        val result = verifier.verify(
            deadline = Long.MAX_VALUE,
            initialObservation = realDetailObservation(playerVisible = true),
            capabilities = capabilities(),
            isActive = { true },
        )

        assertTrue(result.confirmed)
        assertNull(result.skipReason)
        assertEquals(2, device.actions.count { it is PlaybackDeviceAction.ScreenshotAction })
    }

    @Test
    fun `截图非黑时确认起播成功`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(realDetailObservation(playerVisible = true)),
            screenshotResults = listOf(normalScreenshot),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.UNKNOWN)),
        )
        val verifier = PlaybackVerifier(device, FastClock(), fallbackConfig)

        val result = verifier.verify(
            deadline = Long.MAX_VALUE,
            initialObservation = realDetailObservation(playerVisible = true),
            capabilities = capabilities(),
            isActive = { true },
        )

        assertTrue(result.confirmed)
        assertNull(result.skipReason)
    }
}
