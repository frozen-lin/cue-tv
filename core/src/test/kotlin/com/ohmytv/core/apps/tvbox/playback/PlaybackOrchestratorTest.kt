package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.playback.PlaybackConfig
import com.ohmytv.core.playback.PlaybackErrorCode
import com.ohmytv.core.playback.PlaybackRequest
import com.ohmytv.core.playback.PlaybackStep

import com.ohmytv.core.device.DeviceChannel
import com.ohmytv.core.device.DeviceStatus
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.Screenshot
import com.ohmytv.core.apps.tvbox.TvBoxPlugin
import com.ohmytv.core.playback.PlaybackDependencies
import com.ohmytv.core.search.SearchCard
import com.ohmytv.core.search.SearchErrorCode
import com.ohmytv.core.search.SearchOutcome
import com.ohmytv.core.search.SearchSource
import com.ohmytv.core.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackOrchestratorTest {

    private val fastConfig = PlaybackConfig(
        detailTimeoutMs = 2_000L,
        verifyTimeoutMs = 2_000L,
        pollIntervalMs = 500L,
        fullscreenTimeoutMs = 1_500L,
        overallTimeoutMs = 20_000L,
    )

    @Test
    fun `默认播放第一个结果并处理第一次点击只聚焦`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realSearchObservation(),
                realDetailObservation(),
            ),
            mediaStates = listOf(
                MediaState(playbackState = PlaybackState.UNKNOWN),
                MediaState(playbackState = PlaybackState.PLAYING, positionMs = 1_000L),
            ),
        )
        val search = PlaybackSearchGateway(successSearch())
        val progress = mutableListOf<PlaybackStep>()

        val result = PlaybackOrchestrator(device, search, FastClock(), fastConfig).play(
            PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false),
            onProgress = { progress += it.step },
        )

        assertTrue(result.success, result.error)
        assertEquals(PlaybackStep.DONE, result.step)
        assertEquals("庆余年", result.title)
        assertEquals(1, result.episode)
        assertEquals(PlaybackState.PLAYING, result.mediaState.playbackState)
        assertEquals(1, search.calls)
        assertEquals(
            listOf("0.2.0"),
            device.actions.filterIsInstance<PlaybackDeviceAction.Tap>().map { it.nodeId },
        )
        assertEquals(2, device.actions.count { it == PlaybackDeviceAction.PressKey(Key.DPAD_CENTER) })
        assertEquals(
            listOf(PlaybackStep.SEARCHING, PlaybackStep.SELECTING_CARD, PlaybackStep.OPENING_DETAIL,
                PlaybackStep.STARTING, PlaybackStep.VERIFYING, PlaybackStep.PLAYING, PlaybackStep.DONE),
            progress,
        )
    }

    @Test
    fun `确认键误开快速搜索时关闭该页并继续进入详情页`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realSearchObservation(),
                realQuickSearchObservation(),
                realQuickSearchObservation(),
                realQuickSearchObservation(),
                realQuickSearchObservation(),
                realQuickSearchObservation(),
                realQuickSearchObservation(),
                realDetailObservation(),
            ),
            mediaStates = listOf(
                MediaState(playbackState = PlaybackState.UNKNOWN),
                MediaState(playbackState = PlaybackState.PLAYING, positionMs = 1_000L),
            ),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertTrue(result.success, result.error)
        assertEquals(
            2,
            device.actions.count { it == PlaybackDeviceAction.PressKey(Key.BACK) },
        )
    }

    @Test
    fun `点击卡片后已进入详情页时不再额外按确认键`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realDetailObservation(),
            ),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.PLAYING)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig,
        ).play(
            PlaybackRequest(
                keyword = "庆余年",
                cardNodeId = "0.2.1",
                cardTitle = "庆余年 第二季",
                cardSource = "热播┃多线",
                episode = 1,
                fullscreen = false,
            ),
        )

        assertTrue(result.success, result.error)
        assertEquals(
            listOf("0.2.1"),
            device.actions.filterIsInstance<PlaybackDeviceAction.Tap>().map { it.nodeId },
        )
        // 只有起播时的一次确认键，没有为打开详情页额外补按。
        assertEquals(1, device.actions.count { it == PlaybackDeviceAction.PressKey(Key.DPAD_CENTER) })
    }

    @Test
    fun `搜索前先确保目标影视应用在前台`() = runTest {
        val agentApp = Observation(packageName = "com.ohmytv.agent")
        val searchPage = realSearchObservation()
        val device = PlaybackScriptedGateway(
            observations = listOf(
                agentApp,
                searchPage,
                searchPage,
                searchPage,
                realDetailObservation(),
            ),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.PLAYING)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig,
            targetPackageName = "com.huawei.himovceie",
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertTrue(result.success, result.error)
        assertEquals(
            listOf("com.huawei.himovceie"),
            device.actions.filterIsInstance<PlaybackDeviceAction.LaunchApp>().map { it.packageName },
        )
        val launchIndex = device.actions.indexOfFirst { it is PlaybackDeviceAction.LaunchApp }
        val tapIndex = device.actions.indexOfFirst { it is PlaybackDeviceAction.Tap }
        assertTrue(launchIndex >= 0 && tapIndex > launchIndex)
    }

    @Test
    fun `过期的卡片 nodeId 被拒绝且不执行点击`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(realSearchObservation()),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.PLAYING)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig,
        ).play(
            PlaybackRequest(cardNodeId = "0.2.9", episode = 1, fullscreen = false),
        )

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.CARD_STALE, result.errorCode)
        assertTrue(device.actions.none { it is PlaybackDeviceAction.Tap })
        assertTrue(device.actions.none { it == PlaybackDeviceAction.PressKey(Key.DPAD_CENTER) })
    }

    @Test
    fun `多次点击和确认仍无法进入详情页时停止并返回结构化错误`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(realSearchObservation()),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig.copy(detailTimeoutMs = 1_500L),
        ).play(
            PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false),
        )

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.DETAIL_NOT_REACHED, result.errorCode)
        assertTrue(result.suggestion.orEmpty().isNotEmpty())
        // 有界：详情页等待最多进行有限次观测，不会无限循环。
        assertTrue(device.actions.count { it == PlaybackDeviceAction.Observe } <= 10)
        assertTrue(device.actions.none { it == PlaybackDeviceAction.ReadMediaState })
    }

    @Test
    fun `指定第三集时先选中剧集再起播`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realSearchObservation(),
                realDetailObservation(episodeCount = 3),
                realDetailObservation(episodeCount = 3),
            ),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.PLAYING)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig,
        ).play(
            PlaybackRequest(keyword = "庆余年", episode = 3, fullscreen = false),
        )

        assertTrue(result.success, result.error)
        assertEquals(3, result.episode)
        val taps = device.actions.filterIsInstance<PlaybackDeviceAction.Tap>().map { it.nodeId }
        assertEquals(listOf("0.2.0", "0.4.2"), taps)
        assertEquals(2, device.actions.count { it == PlaybackDeviceAction.PressKey(Key.DPAD_CENTER) })
    }

    @Test
    fun `指定剧集超出列表时返回剧集不存在`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realSearchObservation(),
                realDetailObservation(episodeCount = 2),
            ),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 5, fullscreen = false))

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.EPISODE_NOT_FOUND, result.errorCode)
    }

    @Test
    fun `媒体状态不可用时用播放器界面文本确认起播`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realSearchObservation(),
                mockDetailObservation(episodeCount = 3),
                mockPlayerObservation(playing = true),
            ),
            status = playbackStatus(mediaState = false, screenshot = false),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertTrue(result.success, result.error)
        assertEquals("庆余年 第一季", result.title)
        assertTrue(device.actions.none { it == PlaybackDeviceAction.ReadMediaState })
    }

    @Test
    fun `播放器可见但截图全黑时不把黑屏误判为起播成功`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realSearchObservation(),
                realDetailObservation(episodeCount = 3),
                realDetailObservation(episodeCount = 3, playerVisible = true, fullscreen = true),
            ),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.IDLE)),
            status = playbackStatus(mediaState = true, screenshot = true),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig.copy(verifyTimeoutMs = 1_200L, pollIntervalMs = 400L),
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.PLAYBACK_NOT_STARTED, result.errorCode)
        assertTrue(device.actions.any { it is PlaybackDeviceAction.ScreenshotAction })
    }

    @Test
    fun `设备通道不可用时直接返回结构化错误且不搜索`() = runTest {
        val device = PlaybackScriptedGateway(
            status = DeviceStatus(channel = DeviceChannel.NONE, available = false, message = "无通道"),
        )
        val search = PlaybackSearchGateway(successSearch())

        val result = PlaybackOrchestrator(device, search, FastClock(), fastConfig).play(
            PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false),
        )

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.DEVICE_UNAVAILABLE, result.errorCode)
        assertEquals(0, search.calls)
    }

    @Test
    fun `搜索失败和空结果都有明确错误码`() = runTest {
        val failure = PlaybackSearchGateway(
            SearchOutcome(
                success = false,
                message = "远程搜索失败",
                errorCode = SearchErrorCode.REMOTE_UNAVAILABLE,
            ),
        )
        val failureResult = PlaybackOrchestrator(
            PlaybackScriptedGateway(observations = listOf(realSearchObservation())),
            failure,
            FastClock(),
            fastConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertFalse(failureResult.success)
        assertEquals(PlaybackErrorCode.SEARCH_FAILED, failureResult.errorCode)

        val empty = PlaybackSearchGateway(
            SearchOutcome(
                success = true,
                resultCount = 0,
                cards = emptyList(),
                source = SearchSource.REMOTE,
            ),
        )
        val emptyResult = PlaybackOrchestrator(
            PlaybackScriptedGateway(observations = listOf(realSearchObservation())),
            empty,
            FastClock(),
            fastConfig,
        ).play(PlaybackRequest(keyword = "不存在的片", episode = 1, fullscreen = false))

        assertFalse(emptyResult.success)
        assertEquals(PlaybackErrorCode.EMPTY_RESULT, emptyResult.errorCode)
    }

    @Test
    fun `搜索网关抛异常时返回结构化搜索失败`() = runTest {
        val search = PlaybackSearchGateway(successSearch(), throwOnSearch = true)

        val result = PlaybackOrchestrator(
            PlaybackScriptedGateway(observations = listOf(realSearchObservation())),
            search,
            FastClock(),
            fastConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.SEARCH_FAILED, result.errorCode)
    }

    @Test
    fun `起播后点击预览窗进入全屏并报告全屏状态`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realSearchObservation(),
                realDetailObservation(episodeCount = 3),
                realDetailObservation(episodeCount = 3),
                realDetailObservation(episodeCount = 3),
                realDetailObservation(episodeCount = 3, playerVisible = true, fullscreen = true),
            ),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.PLAYING)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = true))

        assertTrue(result.success, result.error)
        assertTrue(result.fullscreen)
        assertTrue(result.warnings.isEmpty())
        assertTrue(
            device.actions.filterIsInstance<PlaybackDeviceAction.Tap>()
                .any { it.nodeId == "0.1.0" },
        )
    }

    @Test
    fun `复用已缓存搜索结果时不再重复调用搜索网关`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realSearchObservation(),
                realDetailObservation(),
            ),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.PLAYING)),
        )
        val search = PlaybackSearchGateway(successSearch())

        val result = PlaybackOrchestrator(device, search, FastClock(), fastConfig).play(
            request = PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false),
            cachedSearch = successSearch(),
        )

        assertTrue(result.success, result.error)
        assertEquals(0, search.calls)
    }

    @Test
    fun `已选卡片可以通过缓存结果补齐标题并播放`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realDetailObservation(),
            ),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.PLAYING)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig,
        ).play(
            request = PlaybackRequest(
                cardNodeId = "0.2.1",
                cardTitle = "庆余年 第二季",
                episode = 1,
                fullscreen = false,
            ),
            cachedSearch = successSearch(),
        )

        assertTrue(result.success, result.error)
        assertEquals("0.2.1", result.cardNodeId)
    }

    @Test
    fun `非法播放请求在编排器入口被拒绝且不执行任何动作`() = runTest {
        val device = PlaybackScriptedGateway(observations = listOf(realSearchObservation()))
        val search = PlaybackSearchGateway(successSearch())
        val orchestrator = PlaybackOrchestrator(device, search, FastClock(), fastConfig)

        val invalidRequests = listOf(
            PlaybackRequest(keyword = null, cardNodeId = null),
            PlaybackRequest(keyword = "   "),
            PlaybackRequest(keyword = "a".repeat(101)),
            PlaybackRequest(keyword = "庆\u0007余年"),
            PlaybackRequest(cardNodeId = "bad-id"),
            PlaybackRequest(cardNodeId = "0.2.0", episode = 0),
            PlaybackRequest(cardNodeId = "0.2.0", episode = 501),
            PlaybackRequest(cardNodeId = "0.2.0", cardTitle = "x".repeat(301)),
            PlaybackRequest(cardNodeId = "0.2.0", cardSource = "x".repeat(301)),
        )

        invalidRequests.forEach { request ->
            val result = orchestrator.play(request)
            assertFalse(result.success)
            assertEquals(PlaybackErrorCode.INVALID_REQUEST, result.errorCode)
        }
        assertTrue(device.actions.isEmpty())
        assertEquals(0, search.calls)
    }

    @Test
    fun `启动目标应用失败时返回设备不可用`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(Observation(packageName = "com.ohmytv.agent")),
            launchFailure = com.ohmytv.core.device.ActionResult(
                success = false,
                error = "启动影视仓失败",
            ),
        )
        val search = PlaybackSearchGateway(successSearch())

        val result = PlaybackOrchestrator(
            device,
            search,
            FastClock(),
            fastConfig,
            targetPackageName = "com.huawei.himovceie",
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.DEVICE_UNAVAILABLE, result.errorCode)
        assertEquals(0, search.calls)
    }

    @Test
    fun `缓存结果对应界面消失时只补一次搜索`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                Observation(packageName = "com.huawei.himovceie"),
                realSearchObservation(),
                realDetailObservation(),
            ),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.PLAYING)),
        )
        val search = PlaybackSearchGateway(successSearch())

        val result = PlaybackOrchestrator(device, search, FastClock(), fastConfig).play(
            request = PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false),
            cachedSearch = successSearch(),
        )

        assertTrue(result.success, result.error)
        assertEquals(1, search.calls)
    }

    @Test
    fun `缓存界面消失后补搜索失败时返回搜索错误`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(Observation(packageName = "com.huawei.himovceie")),
        )
        val search = PlaybackSearchGateway(
            SearchOutcome(
                success = false,
                message = "远程搜索失败",
                errorCode = SearchErrorCode.REMOTE_UNAVAILABLE,
            ),
        )

        val result = PlaybackOrchestrator(device, search, FastClock(), fastConfig).play(
            request = PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false),
            cachedSearch = successSearch(),
        )

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.SEARCH_FAILED, result.errorCode)
        assertEquals(1, search.calls)
    }

    @Test
    fun `详情页没有剧集时返回剧集不存在`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realSearchObservation(),
                realDetailObservation(episodeCount = 0),
            ),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.EPISODE_NOT_FOUND, result.errorCode)
    }

    @Test
    fun `选择剧集点击失败时返回剧集不存在`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realSearchObservation(),
                realDetailObservation(episodeCount = 3),
            ),
            failTapNodeIds = setOf("0.4.2"),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 3, fullscreen = false))

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.EPISODE_NOT_FOUND, result.errorCode)
    }

    @Test
    fun `起播按键失败时返回未起播`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realSearchObservation(),
                realDetailObservation(),
            ),
            failPressKeyAtCall = 1,
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.PLAYBACK_NOT_STARTED, result.errorCode)
    }

    @Test
    fun `连续观测失败时停止确认并返回未起播`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realSearchObservation(),
                realDetailObservation(),
                Observation(error = "无法读取当前界面"),
            ),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.UNKNOWN)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig.copy(verifyTimeoutMs = 3_000L, pollIntervalMs = 500L),
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.PLAYBACK_NOT_STARTED, result.errorCode)
    }

    @Test
    fun `观测失败但媒体状态为播放中时仍确认起播`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realSearchObservation(),
                realDetailObservation(),
                Observation(error = "无法读取当前界面"),
            ),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.PLAYING, positionMs = 1_000L)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig.copy(verifyTimeoutMs = 3_000L, pollIntervalMs = 500L),
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertTrue(result.success, result.error)
        assertEquals(PlaybackState.PLAYING, result.mediaState.playbackState)
    }

    @Test
    fun `播放器界面显示已暂停时以暂停状态确认起播`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realSearchObservation(),
                mockDetailObservation(),
                mockPlayerObservation(playing = false),
            ),
            status = playbackStatus(mediaState = false, screenshot = false),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertTrue(result.success, result.error)
        assertEquals(PlaybackState.PAUSED, result.mediaState.playbackState)
    }

    @Test
    fun `截图非黑时确认起播`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realSearchObservation(),
                realDetailObservation(),
                realDetailObservation(playerVisible = true, fullscreen = true),
            ),
            screenshotResults = listOf(
                Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = false),
            ),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.UNKNOWN)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false))

        assertTrue(result.success, result.error)
        assertTrue(device.actions.any { it is PlaybackDeviceAction.ScreenshotAction })
    }

    @Test
    fun `无法确认全屏时仍返回起播成功并带警告`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realSearchObservation(),
                realDetailObservation(),
            ),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.PLAYING)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig.copy(fullscreenTimeoutMs = 800L, pollIntervalMs = 400L),
        ).play(PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = true))

        assertTrue(result.success, result.error)
        assertFalse(result.fullscreen)
        assertTrue(result.warnings.isNotEmpty())
    }

    @Test
    fun `剧集点击后已开始播放时不再额外按确认键`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(
                realSearchObservation(),
                realSearchObservation(),
                realDetailObservation(episodeCount = 3),
                realDetailObservation(episodeCount = 3, playerVisible = true, fullscreen = true),
            ),
            mediaStates = listOf(MediaState(playbackState = PlaybackState.PLAYING)),
        )

        val result = PlaybackOrchestrator(
            device,
            PlaybackSearchGateway(successSearch()),
            FastClock(),
            fastConfig,
        ).play(PlaybackRequest(keyword = "庆余年", episode = 3, fullscreen = false))

        assertTrue(result.success, result.error)
        // 只有打开详情页时按了一次确认键。
        assertEquals(1, device.actions.count { it == PlaybackDeviceAction.PressKey(Key.DPAD_CENTER) })
    }

    @Test
    fun `失去控制权时立即取消编排且不操作设备`() = runTest {
        val device = PlaybackScriptedGateway(
            observations = listOf(realSearchObservation(), realDetailObservation()),
        )
        val search = PlaybackSearchGateway(successSearch())

        assertFailsWith<CancellationException> {
            PlaybackOrchestrator(device, search, FastClock(), fastConfig).play(
                request = PlaybackRequest(keyword = "庆余年", episode = 1, fullscreen = false),
                isActive = { false },
            )
        }

        assertTrue(device.actions.isEmpty())
        assertEquals(0, search.calls)
    }

    @Test
    fun `插件工厂返回影视仓播放编排端口`() {
        val port = TvBoxPlugin().playbackOrchestratorPort(
            PlaybackDependencies(
                device = PlaybackScriptedGateway(),
                searchGateway = null,
                clock = FastClock(),
                targetPackageName = "com.huawei.himovceie",
            ),
        )

        assertTrue(port is PlaybackOrchestrator)
    }

    private fun successSearch(): SearchOutcome = SearchOutcome(
        success = true,
        resultCount = 3,
        totalSources = 32,
        cards = listOf(
            SearchCard("庆余年", "玩偶哥哥┃4K弹幕", "全36集", "0.2.0"),
            SearchCard("庆余年 第二季", "热播┃多线", "全36集", "0.2.1"),
            SearchCard("庆余年 特辑", "玩偶哥哥┃4K弹幕", "纪录片", "0.2.2"),
        ),
        source = SearchSource.REMOTE,
    )

    /** 只推进时间、不真正等待的时钟，让超时测试快速结束。 */
    private class FastClock : Clock {
        private var current = 0L

        override fun nowMillis(): Long = current

        override suspend fun sleep(ms: Long) {
            current += ms
        }
    }
}
