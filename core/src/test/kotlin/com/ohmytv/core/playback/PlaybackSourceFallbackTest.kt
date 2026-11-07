package com.ohmytv.core.playback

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

class PlaybackSourceFallbackTest {

    private val fallbackConfig = PlaybackConfig(
        detailTimeoutMs = 2_000L,
        verifyTimeoutMs = 1_200L,
        pollIntervalMs = 400L,
        fullscreenTimeoutMs = 1_000L,
        overallTimeoutMs = 20_000L,
        maxSources = 3,
        sourceAttemptTimeoutMs = 3_000L,
        fallbackOverallTimeoutMs = 30_000L,
    )

    @Test
    fun `首个来源黑屏时自动切换到下一个来源并起播`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realDetailObservation(
                    source = "来源：热播┃多线",
                    quickSearch = true,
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
                ),
                realQuickSearchObservation(
                    listOf(
                        QuickSourceFixture("热播┃多线"),
                        QuickSourceFixture("玩偶哥哥┃4K弹幕"),
                    ),
                ),
                realDetailObservation(
                    source = "来源：玩偶哥哥┃4K弹幕",
                    quickSearch = true,
                ),
            ),
            mediaStates = listOf(
                MediaState(playbackState = PlaybackState.IDLE),
                MediaState(playbackState = PlaybackState.IDLE),
                MediaState(playbackState = PlaybackState.PLAYING, positionMs = 1_000L),
            ),
            screenshotResults = listOf(Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = true)),
        )
        val progress = mutableListOf<PlaybackProgress>()

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fallbackConfig,
        ).play(
            request = PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false),
        ) { progress += it }

        assertTrue(result.success, result.error)
        assertEquals("玩偶哥哥┃4K弹幕", result.finalSource)
        assertEquals(2, result.attemptedSources.size)
        assertEquals(SourceSkipReason.BLACK_SCREEN, result.attemptedSources[0].reason)
        assertTrue(result.attemptedSources[1].success)
        assertEquals(
            listOf("热播┃多线", "玩偶哥哥┃4K弹幕"),
            result.attemptedSources.map { it.source },
        )
        assertTrue(progress.any { it.step == PlaybackStep.SWITCHING_SOURCE })
        val done = progress.last { it.step == PlaybackStep.DONE }
        assertEquals("玩偶哥哥┃4K弹幕", done.finalSource)
        assertEquals(2, done.attemptedSources.size)
        assertTrue(device.actions.contains(PlaybackDeviceAction.PressKey(Key.BACK)))
        assertEquals(
            listOf("0.2.0", "0.10", "0.2.1"),
            device.actions.filterIsInstance<PlaybackDeviceAction.Tap>().map { it.nodeId },
        )
    }

    @Test
    fun `Surface 黑屏且无媒体会话时不换源`() = runTest {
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
            ),
            // 无 MediaSession 的 Surface 渲染源解析为 UNKNOWN，不能作为黑屏证据。
            mediaStates = listOf(MediaState(playbackState = PlaybackState.UNKNOWN)),
            screenshotResults = listOf(Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = true)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fallbackConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.PLAYBACK_NOT_STARTED, result.errorCode)
        assertTrue(result.attemptedSources.isEmpty())
        val taps = device.actions.filterIsInstance<PlaybackDeviceAction.Tap>().map { it.nodeId }
        assertTrue("0.10" !in taps, "不应打开快速搜索换源")
    }

    @Test
    fun `播放器控制栏的会员按钮不会触发换源`() = runTest {
        val player = realDetailObservation(
            source = "来源：热播┃多线",
            quickSearch = true,
            playerVisible = true,
            fullscreen = true,
        )
        val playerWithVipEntry = player.copy(
            nodes = player.nodes + fixtureNode(
                nodeId = "0.12",
                text = "会员",
                className = "android.widget.Button",
                clickable = true,
            ),
        )
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realDetailObservation(source = "来源：热播┃多线", quickSearch = true),
                playerWithVipEntry,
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
        assertTrue(result.attemptedSources.isEmpty())
        val taps = device.actions.filterIsInstance<PlaybackDeviceAction.Tap>().map { it.nodeId }
        assertTrue("0.10" !in taps, "不应打开快速搜索换源")
    }

    @Test
    fun `命中 VIP 的来源被跳过且不点击购买按钮`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realDetailObservation(
                    source = "来源：VIP专享┃会员",
                    quickSearch = true,
                    blockedButton = "开通会员",
                ),
                realQuickSearchObservation(
                    listOf(
                        QuickSourceFixture("VIP专享┃会员"),
                        QuickSourceFixture("玩偶哥哥┃4K弹幕"),
                    ),
                ),
                realDetailObservation(
                    source = "来源：玩偶哥哥┃4K弹幕",
                    quickSearch = true,
                ),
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
        val taps = device.actions.filterIsInstance<PlaybackDeviceAction.Tap>().map { it.nodeId }
        // 只有搜索结果的 0.2.0 被点击；快速搜索里的 VIP 来源卡片 0.2.0 不应被点击。
        assertEquals(1, taps.count { it == "0.2.0" })
        assertTrue("0.11" !in taps, "不应点击购买按钮")
        assertTrue("0.10" in taps)
        assertTrue("0.2.1" in taps)
    }

    @Test
    fun `所有来源都失败时返回 ALL_SOURCES_FAILED 且不无限重试`() = runTest {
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
                realDetailObservation(source = "来源：玩偶哥哥┃4K弹幕", quickSearch = true),
                realDetailObservation(
                    source = "来源：玩偶哥哥┃4K弹幕",
                    quickSearch = true,
                    playerVisible = true,
                    fullscreen = true,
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
                MediaState(playbackState = PlaybackState.IDLE),
                MediaState(playbackState = PlaybackState.IDLE),
            ),
            screenshotResults = listOf(Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = true)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fallbackConfig.copy(maxSources = 2),
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.ALL_SOURCES_FAILED, result.errorCode)
        assertEquals(2, result.attemptedSources.size)
        assertTrue(result.attemptedSources.all { it.reason == SourceSkipReason.BLACK_SCREEN })
        // 有界：只尝试两个来源，不会重复点击。
        assertEquals(
            2,
            device.actions.filterIsInstance<PlaybackDeviceAction.Tap>()
                .count { it.nodeId == "0.2.0" || it.nodeId == "0.2.1" },
        )
    }

    @Test
    fun `快速搜索为空时返回 NO_USABLE_SOURCE`() = runTest {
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
                realQuickSearchEmptyObservation(),
            ),
            mediaStates = listOf(
                MediaState(playbackState = PlaybackState.IDLE),
                MediaState(playbackState = PlaybackState.IDLE),
            ),
            screenshotResults = listOf(Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = true)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fallbackConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.NO_USABLE_SOURCE, result.errorCode)
        assertEquals(1, result.attemptedSources.size)
        assertEquals(SourceSkipReason.BLACK_SCREEN, result.attemptedSources.single().reason)
    }

    @Test
    fun `单个来源等待超时后继续下一个来源`() = runTest {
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
                        QuickSourceFixture("奶酪┃秒播"),
                    ),
                ),
                // 点击第二个来源后，详情页来源始终没有变化，触发单源超时。
                realDetailObservation(source = "来源：热播┃多线", quickSearch = true),
                realDetailObservation(source = "来源：热播┃多线", quickSearch = true),
                realDetailObservation(source = "来源：热播┃多线", quickSearch = true),
                realQuickSearchObservation(
                    listOf(
                        QuickSourceFixture("热播┃多线"),
                        QuickSourceFixture("玩偶哥哥┃4K弹幕"),
                        QuickSourceFixture("奶酪┃秒播"),
                    ),
                ),
                realDetailObservation(source = "来源：奶酪┃秒播", quickSearch = true),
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
        assertEquals("奶酪┃秒播", result.finalSource)
        assertEquals(3, result.attemptedSources.size)
        assertEquals(SourceSkipReason.BLACK_SCREEN, result.attemptedSources[0].reason)
        assertEquals(SourceSkipReason.SOURCE_UNCHANGED, result.attemptedSources[1].reason)
        assertTrue(result.attemptedSources[2].success)
    }

    @Test
    fun `最大来源数限制不会尝试列表中的全部来源`() = runTest {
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
                        QuickSourceFixture("奶酪┃秒播"),
                        QuickSourceFixture("比特┃不卡"),
                        QuickSourceFixture("更多来源"),
                    ),
                ),
                realDetailObservation(source = "来源：玩偶哥哥┃4K弹幕", quickSearch = true),
                realDetailObservation(
                    source = "来源：玩偶哥哥┃4K弹幕",
                    quickSearch = true,
                    playerVisible = true,
                    fullscreen = true,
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
                MediaState(playbackState = PlaybackState.IDLE),
                MediaState(playbackState = PlaybackState.IDLE),
            ),
            screenshotResults = listOf(Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = true)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fallbackConfig.copy(maxSources = 2),
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.ALL_SOURCES_FAILED, result.errorCode)
        assertEquals(2, result.attemptedSources.size)
        val tappedSources = device.actions.filterIsInstance<PlaybackDeviceAction.Tap>()
            .mapNotNull { it.nodeId }
        assertTrue("0.2.2" !in tappedSources)
        assertTrue("0.2.3" !in tappedSources)
        assertTrue("0.2.4" !in tappedSources)
    }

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

    private fun successSearch() = com.ohmytv.core.search.SearchOutcome(
        success = true,
        resultCount = 3,
        totalSources = 32,
        cards = listOf(
            com.ohmytv.core.search.SearchCard("庆余年", "热播┃多线", "全36集", "0.2.0"),
        ),
        source = com.ohmytv.core.search.SearchSource.REMOTE,
    )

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

    private class FastClock : com.ohmytv.core.time.Clock {
        private var current = 0L

        override fun nowMillis(): Long = current

        override suspend fun sleep(ms: Long) {
            current += ms
        }
    }
}
