package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.playback.PlaybackConfig
import com.ohmytv.core.playback.PlaybackErrorCode
import com.ohmytv.core.playback.PlaybackProgress
import com.ohmytv.core.playback.PlaybackRequest
import com.ohmytv.core.playback.PlaybackStep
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

class PlaybackSourceFallbackTest : PlaybackSourceFallbackTestSupport() {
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
            onProgress = { progress += it },
        )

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
    fun `无媒体会话且截图全黑时判定黑屏并尝试换源`() = runTest {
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
            // 真实影视仓不注册 MediaSession，媒体状态只能是 UNKNOWN；
            // 正常起播依赖非黑截图确认，整段确认窗口全黑即视为来源不可用。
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
        assertEquals(PlaybackErrorCode.ALL_SOURCES_FAILED, result.errorCode)
        assertEquals(SourceSkipReason.BLACK_SCREEN, result.attemptedSources.single().reason)
        assertTrue(device.actions.contains(PlaybackDeviceAction.PressKey(Key.BACK)))
        val taps = device.actions.filterIsInstance<PlaybackDeviceAction.Tap>().map { it.nodeId }
        assertTrue("0.10" !in taps, "未能回到详情页时不应点击快速搜索")
    }

    @Test
    fun `媒体状态播放中时黑屏截图不触发换源`() = runTest {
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
            // Surface 渲染导致截图黑屏，但媒体状态确认正在播放时不能换源。
            mediaStates = listOf(MediaState(playbackState = PlaybackState.PLAYING)),
            screenshotResults = listOf(Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = true)),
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
    fun `默认关闭换源时单源失败即返回且不点击其他来源`() = runTest {
        // 默认配置必须保持停用状态，避免黑屏误报再次触发自动换源。
        assertFalse(PlaybackConfig().sourceFallbackEnabled)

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
            mediaStates = listOf(MediaState(playbackState = PlaybackState.UNKNOWN)),
            screenshotResults = listOf(Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = true)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fallbackConfig.copy(sourceFallbackEnabled = false),
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.PLAYBACK_NOT_STARTED, result.errorCode)
        assertTrue(result.attemptedSources.isEmpty())
        assertTrue(result.suggestion.orEmpty().contains("未自动换源"))
        val taps = device.actions.filterIsInstance<PlaybackDeviceAction.Tap>().map { it.nodeId }
        assertTrue("0.10" !in taps, "不应点击快速搜索换源")
        assertTrue("0.2.1" !in taps, "不应点击其他来源")
    }

    @Test
    fun `默认关闭换源时命中付费墙即返回且不点击其他来源`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realDetailObservation(source = "来源：VIP专享┃会员", quickSearch = true),
            ),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.PLAYING)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fallbackConfig.copy(sourceFallbackEnabled = false),
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.SOURCE_BLOCKED, result.errorCode)
        assertTrue(result.attemptedSources.isEmpty())
        val taps = device.actions.filterIsInstance<PlaybackDeviceAction.Tap>().map { it.nodeId }
        assertTrue("0.10" !in taps, "不应点击快速搜索换源")
        assertTrue("0.2.1" !in taps, "不应点击其他来源")
    }
}
