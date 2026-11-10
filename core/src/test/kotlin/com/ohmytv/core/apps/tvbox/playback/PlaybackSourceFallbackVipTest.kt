package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.playback.PlaybackErrorCode
import com.ohmytv.core.playback.PlaybackRequest
import com.ohmytv.core.playback.SourceSkipReason

import com.ohmytv.core.device.ActionResult
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.DeviceStatus
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.Screenshot
import com.ohmytv.core.device.SwipeDirection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackSourceFallbackVipTest : PlaybackSourceFallbackTestSupport() {
    @Test
    fun `换源过程中失去控制权立即取消且不再操作设备`() = runTest {
        val base = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realDetailObservation(source = "来源：热播┃多线", quickSearch = true),
                realDetailObservation(
                    source = "来源：热播┃多线",
                    quickSearch = true,
                    playerVisible = true,
                    fullscreen = true,
                ),
                realDetailObservation(
                    source = "来源：热播┃多线",
                    quickSearch = true,
                    playerVisible = true,
                    fullscreen = true,
                ),
                realDetailObservation(source = "来源：热播┃多线", quickSearch = true),
                realQuickSearchObservation(
                    listOf(
                        QuickSourceFixture("热播┃多线"),
                        QuickSourceFixture("玩偶哥哥┃4K弹幕"),
                    ),
                ),
            ),
            mediaStates = listOf(
                MediaState(playbackState = PlaybackState.IDLE),
                MediaState(playbackState = PlaybackState.IDLE),
            ),
            screenshotResults = listOf(Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = true)),
        )
        val gateway = CancelAfterBackGateway(base)

        assertFailsWith<CancellationException> {
            PlaybackOrchestrator(
                gateway,
                PlaybackSearchGateway(successSearch()),
                FastClock(),
                fallbackConfig,
            ).play(
                request = PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false),
                isActive = { gateway.active },
            )
        }

        assertTrue(base.actions.contains(PlaybackDeviceAction.PressKey(Key.BACK)))
        assertTrue(base.actions.none { it is PlaybackDeviceAction.Tap && it.nodeId == "0.10" })
    }

    @Test
    fun `全屏播放时最多按两次返回键回到详情页`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realDetailObservation(source = "来源：热播┃多线", quickSearch = true),
                realDetailObservation(
                    source = "来源：热播┃多线",
                    quickSearch = true,
                    playerVisible = true,
                    fullscreen = true,
                ),
                realDetailObservation(
                    source = "来源：热播┃多线",
                    quickSearch = true,
                    playerVisible = true,
                    fullscreen = true,
                ),
                realDetailObservation(
                    source = "来源：热播┃多线",
                    quickSearch = true,
                    playerVisible = true,
                    fullscreen = true,
                ),
                realDetailObservation(
                    source = "来源：热播┃多线",
                    quickSearch = true,
                    playerVisible = true,
                    fullscreen = true,
                ),
                realDetailObservation(
                    source = "来源：热播┃多线",
                    quickSearch = true,
                    playerVisible = true,
                    fullscreen = true,
                ),
                realDetailObservation(source = "来源：热播┃多线", quickSearch = true),
                realQuickSearchObservation(
                    listOf(
                        QuickSourceFixture("热播┃多线"),
                        QuickSourceFixture("玩偶哥哥┃4K弹幕"),
                    ),
                ),
                realDetailObservation(source = "来源：玩偶哥哥┃4K弹幕", quickSearch = true),
            ),
            mediaStates = listOf(
                MediaState(playbackState = PlaybackState.IDLE),
                MediaState(playbackState = PlaybackState.IDLE),
                MediaState(playbackState = PlaybackState.PLAYING),
            ),
            screenshotResults = listOf(Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = true)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fallbackConfig.copy(sourceAttemptTimeoutMs = 1_200L),
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertTrue(result.success, result.error)
        assertEquals("玩偶哥哥┃4K弹幕", result.finalSource)
        assertEquals(
            2,
            device.actions.count { it == PlaybackDeviceAction.PressKey(Key.BACK) },
        )
    }

    @Test
    fun `起播后出现开通会员弹窗时跳过该来源`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realDetailObservation(source = "来源：热播┃多线", quickSearch = true),
                realDetailObservation(
                    source = "来源：热播┃多线",
                    quickSearch = true,
                    playerVisible = true,
                    fullscreen = true,
                    blockedButton = "开通会员",
                ),
                realDetailObservation(source = "来源：热播┃多线", quickSearch = true),
                realQuickSearchObservation(
                    listOf(
                        QuickSourceFixture("热播┃多线"),
                        QuickSourceFixture("玩偶哥哥┃4K弹幕"),
                    ),
                ),
                realDetailObservation(source = "来源：玩偶哥哥┃4K弹幕", quickSearch = true),
            ),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.PLAYING)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fallbackConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertTrue(result.success, result.error)
        assertEquals("玩偶哥哥┃4K弹幕", result.finalSource)
        assertEquals(SourceSkipReason.VIP_REQUIRED, result.attemptedSources.first().reason)
        assertTrue(device.actions.none { it is PlaybackDeviceAction.Tap && it.nodeId == "0.11" })
    }

    @Test
    fun `选择来源后直接起播时不再按确认键`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realDetailObservation(source = "来源：热播┃多线", quickSearch = true),
                realDetailObservation(
                    source = "来源：热播┃多线",
                    quickSearch = true,
                    playerVisible = true,
                    fullscreen = true,
                ),
                realDetailObservation(
                    source = "来源：热播┃多线",
                    quickSearch = true,
                    playerVisible = true,
                    fullscreen = true,
                ),
                realDetailObservation(source = "来源：热播┃多线", quickSearch = true),
                realQuickSearchObservation(
                    listOf(
                        QuickSourceFixture("热播┃多线"),
                        QuickSourceFixture("玩偶哥哥┃4K弹幕"),
                    ),
                ),
                realDetailObservation(
                    source = "来源：玩偶哥哥┃4K弹幕",
                    quickSearch = true,
                    playerVisible = true,
                    fullscreen = true,
                ),
            ),
            mediaStates = listOf(
                MediaState(playbackState = PlaybackState.IDLE),
                MediaState(playbackState = PlaybackState.IDLE),
                MediaState(playbackState = PlaybackState.PLAYING),
            ),
            screenshotResults = listOf(Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = true)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fallbackConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertTrue(result.success, result.error)
        assertEquals("玩偶哥哥┃4K弹幕", result.finalSource)
        // 首个来源按一次确认键起播；第二个来源直接起播，不再按键。
        assertEquals(
            1,
            device.actions.count { it == PlaybackDeviceAction.PressKey(Key.DPAD_CENTER) },
        )
    }

    @Test
    fun `详情页来源带额外后缀时仍能识别切换成功`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realDetailObservation(source = "来源：热播┃多线", quickSearch = true),
                realDetailObservation(
                    source = "来源：热播┃多线",
                    quickSearch = true,
                    playerVisible = true,
                    fullscreen = true,
                ),
                realDetailObservation(
                    source = "来源：热播┃多线",
                    quickSearch = true,
                    playerVisible = true,
                    fullscreen = true,
                ),
                realDetailObservation(source = "来源：热播┃多线", quickSearch = true),
                realQuickSearchObservation(
                    listOf(
                        QuickSourceFixture("热播┃多线"),
                        QuickSourceFixture("玩偶哥哥┃4K弹幕"),
                    ),
                ),
                realDetailObservation(
                    source = "来源：玩偶哥哥┃4K弹幕 高清",
                    quickSearch = true,
                ),
            ),
            mediaStates = listOf(
                MediaState(playbackState = PlaybackState.IDLE),
                MediaState(playbackState = PlaybackState.IDLE),
                MediaState(playbackState = PlaybackState.PLAYING),
            ),
            screenshotResults = listOf(Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = true)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fallbackConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertTrue(result.success, result.error)
        assertEquals("玩偶哥哥┃4K弹幕", result.finalSource)
        assertTrue(result.attemptedSources.last().success)
    }

    @Test
    fun `焦点在立即开通按钮上时不按确认键并跳过来源`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realDetailObservation(
                    source = "来源：热播┃多线",
                    quickSearch = true,
                    blockedButton = "立即开通",
                    blockedButtonFocused = true,
                ),
                realQuickSearchObservation(
                    listOf(
                        QuickSourceFixture("热播┃多线"),
                        QuickSourceFixture("玩偶哥哥┃4K弹幕"),
                    ),
                ),
                realDetailObservation(source = "来源：玩偶哥哥┃4K弹幕", quickSearch = true),
            ),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.PLAYING)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fallbackConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertTrue(result.success, result.error)
        assertEquals("玩偶哥哥┃4K弹幕", result.finalSource)
        assertEquals(SourceSkipReason.PURCHASE_REQUIRED, result.attemptedSources.first().reason)
        val actions = device.actions
        val quickSearchIndex = actions.indexOfFirst {
            it is PlaybackDeviceAction.Tap && it.nodeId == "0.10"
        }
        val centerIndex = actions.indexOfFirst {
            it == PlaybackDeviceAction.PressKey(Key.DPAD_CENTER)
        }
        // 被阻断的来源没有按确认键；唯一一次确认键发生在换源之后。
        assertTrue(quickSearchIndex >= 0 && centerIndex > quickSearchIndex)
        assertEquals(
            1,
            actions.count { it == PlaybackDeviceAction.PressKey(Key.DPAD_CENTER) },
        )
        assertTrue(actions.none { it is PlaybackDeviceAction.Tap && it.nodeId == "0.11" })
    }

    @Test
    fun `无快速搜索入口时 VIP 来源返回 SOURCE_BLOCKED`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realDetailObservation(
                    source = "来源：VIP专享┃会员",
                    blockedButton = "开通会员",
                ),
            ),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fallbackConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.SOURCE_BLOCKED, result.errorCode)
        assertEquals(1, result.attemptedSources.size)
        assertEquals(SourceSkipReason.VIP_REQUIRED, result.attemptedSources.single().reason)
        assertTrue(device.actions.none { it is PlaybackDeviceAction.Tap && it.nodeId == "0.11" })
    }

    @Test
    fun `快速搜索入口点击失败时返回 ALL_SOURCES_FAILED`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realDetailObservation(source = "来源：热播┃多线", quickSearch = true),
                realDetailObservation(
                    source = "来源：热播┃多线",
                    quickSearch = true,
                    playerVisible = true,
                    fullscreen = true,
                ),
                realDetailObservation(
                    source = "来源：热播┃多线",
                    quickSearch = true,
                    playerVisible = true,
                    fullscreen = true,
                ),
                realDetailObservation(source = "来源：热播┃多线", quickSearch = true),
            ),
            mediaStates = listOf(
                MediaState(playbackState = PlaybackState.IDLE),
                MediaState(playbackState = PlaybackState.IDLE),
            ),
            screenshotResults = listOf(Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = true)),
            failTapNodeIds = setOf("0.10"),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fallbackConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.ALL_SOURCES_FAILED, result.errorCode)
        assertEquals(1, result.attemptedSources.size)
    }

    /** 按 BACK 之后立即标记控制权丢失，验证换源循环不会继续操作设备。 */
    private class CancelAfterBackGateway(
        private val delegate: DeviceGateway,
    ) : DeviceGateway by delegate {
        @Volatile
        var active: Boolean = true
            private set

        override suspend fun pressKey(key: Key, count: Int): ActionResult {
            val result = delegate.pressKey(key, count)
            if (key == Key.BACK) {
                active = false
            }
            return result
        }
    }
}
