package com.ohmytv.server

import com.ohmytv.core.apps.ActiveAppPlugin
import com.ohmytv.core.apps.TargetAppResolution
import com.ohmytv.core.apps.qigua.QiguaPlugin
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.playback.PlaybackConfig
import com.ohmytv.core.playback.PlaybackErrorCode
import com.ohmytv.core.apps.tvbox.playback.PlaybackOrchestrator
import com.ohmytv.core.search.SearchCard
import com.ohmytv.core.search.SearchOutcome
import com.ohmytv.core.search.SearchSource
import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.DeviceLimits
import com.ohmytv.protocol.PlaybackActionNames
import com.ohmytv.protocol.ProtocolJson
import com.ohmytv.protocol.ServerMessage
import com.ohmytv.server.commands.PlaybackCommandHandler
import com.ohmytv.testkit.DeviceAction
import com.ohmytv.testkit.DeviceScript
import com.ohmytv.testkit.FakeClock
import com.ohmytv.testkit.FakeDeviceGateway
import com.ohmytv.testkit.FakeSearchGateway
import com.ohmytv.testkit.ScriptedDeviceGateway
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import io.ktor.websocket.close
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PlaybackCommandTest {

    @Test
    fun `默认应用没有起播编排时返回结构化错误并提示指定其他应用`() = runTest {
        val handler = PlaybackCommandHandler(
            orchestrator = null,
            device = FakeDeviceGateway(),
            config = TvAgentConfig(),
            orchestratorProvider = { null },
            defaultAppResolution = {
                TargetAppResolution(
                    targetPlugin = ActiveAppPlugin(
                        QiguaPlugin(),
                        "com.gitvdemo.video",
                        "12.0",
                    ),
                    defaultAppId = "qigua",
                    defaultAppInstalled = true,
                )
            },
        )

        val result = handler.play(
            message = ClientMessage.Play(keyword = "庆余年"),
            cachedSearch = null,
            onProgress = {},
        )

        assertFalse(result.success)
        assertEquals(PlaybackErrorCode.DEVICE_UNAVAILABLE, result.errorCode)
        assertTrue(result.suggestion.orEmpty().contains("请指定其他应用"))
    }

    @Test
    fun `播放和播放控制消息可以完成协议往返`() {
        val play = ClientMessage.Play(
            keyword = "庆余年",
            cardNodeId = "0.2.0",
            cardTitle = "庆余年",
            cardSource = "玩偶哥哥",
            episode = 3,
            fullscreen = true,
        )
        val decodedPlay = ProtocolJson.decodeFromString(
            ClientMessage.serializer(),
            ProtocolJson.encodeToString(ClientMessage.serializer(), play),
        )
        assertEquals(play, decodedPlay)

        val action = ClientMessage.PlaybackAction(PlaybackActionNames.VOLUME_UP)
        assertEquals(
            action,
            ProtocolJson.decodeFromString(
                ClientMessage.serializer(),
                ProtocolJson.encodeToString(ClientMessage.serializer(), action),
            ),
        )

        val state = ServerMessage.PlaybackState(
            com.ohmytv.protocol.PlaybackStateDto(
                step = "playing",
                success = true,
                title = "庆余年",
                episode = 1,
                fullscreen = true,
                mediaState = com.ohmytv.protocol.MediaStateDto(
                    playbackState = "playing",
                    positionMs = 1_000L,
                ),
            ),
        )
        assertEquals(
            state,
            ProtocolJson.decodeFromString(
                ServerMessage.serializer(),
                ProtocolJson.encodeToString(ServerMessage.serializer(), state),
            ),
        )
    }

    @Test
    fun `播放命令完成搜索选卡进详情起播并返回状态`() = testApplication {
        val device = playbackDevice(
            DeviceScript(
                observations = listOf(
                    searchObservation(),
                    searchObservation(),
                    detailObservation(),
                    detailObservation(),
                ),
                mediaStates = listOf(
                    MediaState(playbackState = PlaybackState.UNKNOWN),
                    MediaState(playbackState = PlaybackState.PLAYING, positionMs = 2_000L),
                ),
            ),
        )
        val search = FakeSearchGateway().apply { enqueueSuccess(3, 32, cards()) }
        val controller = startAgent(
            deviceGateway = device,
            searchGateway = search,
            playbackOrchestratorPort = orchestrator(device, search),
        )
        val ws = openPlaybackSession(controller)

        ws.sendClientMessage(ClientMessage.Play(keyword = "庆余年", episode = 1, fullscreen = false))
        val messages = ws.receivePlaybackUntilDone()

        val states = messages.filterIsInstance<ServerMessage.PlaybackState>().map { it.state }
        assertEquals("playback", assertIs<ServerMessage.State>(messages.first()).state)
        assertTrue(states.any { it.step == "selecting_card" })
        assertTrue(states.any { it.step == "starting" })
        assertTrue(states.any { it.step == "playing" })
        val final = states.last()
        assertTrue(final.success)
        assertEquals("done", final.step)
        assertEquals("庆余年", final.title)
        assertEquals(1, final.episode)
        assertEquals("playing", final.mediaState?.playbackState)
        assertTrue(messages.last() is ServerMessage.TaskDone)
        assertTrue(
            device.actions.filterIsInstance<DeviceAction.Tap>()
                .any { it.nodeId == "0.2.0" },
        )
        assertEquals(
            2,
            device.actions.count {
                it == DeviceAction.PressKey(com.ohmytv.core.device.Key.DPAD_CENTER, 1)
            },
        )
        ws.close()
    }

    @Test
    fun `播放任务进行中仍能处理其他消息`() = testApplication {
        val device = playbackDevice(
            DeviceScript(
                observations = listOf(searchObservation(), detailObservation()),
                mediaStates = listOf(MediaState(playbackState = PlaybackState.PLAYING)),
            ),
        )
        val slowSearch = object : com.ohmytv.core.search.SearchGateway {
            override suspend fun search(keyword: String): SearchOutcome {
                delay(800)
                return SearchOutcome(
                    success = true,
                    resultCount = 3,
                    totalSources = 32,
                    cards = cards(),
                    source = SearchSource.REMOTE,
                )
            }
        }
        val controller = startAgent(
            deviceGateway = device,
            searchGateway = slowSearch,
            playbackOrchestratorPort = PlaybackOrchestrator(
                device = device,
                searchGateway = slowSearch,
                clock = FakeClock(),
                config = PlaybackConfig(
                    detailTimeoutMs = 2_000L,
                    verifyTimeoutMs = 2_000L,
                    pollIntervalMs = 400L,
                    overallTimeoutMs = 20_000L,
                    sourceFallbackEnabled = true,
                ),
            ),
        )
        val ws = openPlaybackSession(controller)

        ws.sendClientMessage(ClientMessage.Play(keyword = "庆余年", episode = 1, fullscreen = false))
        ws.sendClientMessage(ClientMessage.Text("播放中仍可发消息"))

        var receivedBeforeDone = false
        val messages = mutableListOf<ServerMessage>()
        withTimeout(10_000) {
            while (true) {
                val message = ws.receiveMessage()
                messages += message
                if (message is ServerMessage.State && message.state == "received") {
                    receivedBeforeDone = true
                    continue
                }
                if (message is ServerMessage.TaskDone) {
                    break
                }
                if (message is ServerMessage.PlaybackState && !message.state.success) {
                    break
                }
            }
        }

        assertTrue(receivedBeforeDone, "播放进行中必须仍能处理文字消息")
        assertTrue(messages.last() is ServerMessage.TaskDone)
        ws.close()
    }

    @Test
    fun `播放失败的最终状态包含结构化错误`() = testApplication {
        val device = playbackDevice(
            DeviceScript(observations = listOf(realSearchOnlyObservation())),
        )
        val search = FakeSearchGateway().apply { enqueueSuccess(3, 32, cards()) }
        val controller = startAgent(
            deviceGateway = device,
            searchGateway = search,
            playbackOrchestratorPort = orchestrator(
                device,
                search,
                PlaybackConfig(
                    detailTimeoutMs = 1_000L,
                    verifyTimeoutMs = 1_000L,
                    pollIntervalMs = 400L,
                    overallTimeoutMs = 10_000L,
                    sourceFallbackEnabled = true,
                ),
            ),
        )
        val ws = openPlaybackSession(controller)

        ws.sendClientMessage(ClientMessage.Play(keyword = "庆余年", episode = 1, fullscreen = false))
        val messages = ws.receivePlaybackUntilDone(expectDone = false)

        val final = messages.filterIsInstance<ServerMessage.PlaybackState>().last().state
        assertFalse(final.success)
        assertEquals("DETAIL_NOT_REACHED", final.errorCode)
        assertTrue(final.error.orEmpty().isNotEmpty())
        assertTrue(final.suggestion.orEmpty().isNotEmpty())
        ws.close()
    }

    @Test
    fun `非法播放参数在协议边界被拒绝且不触发设备动作`() = testApplication {
        val device = ScriptedDeviceGateway()
        val search = FakeSearchGateway()
        val controller = startAgent(
            deviceGateway = device,
            searchGateway = search,
            playbackOrchestratorPort = orchestrator(device, search),
        )
        val ws = openPlaybackSession(controller)

        listOf(
            ClientMessage.Play(keyword = null, cardNodeId = null),
            ClientMessage.Play(keyword = "   "),
            ClientMessage.Play(keyword = "a".repeat(DeviceLimits.MAX_SEARCH_KEYWORD_LENGTH + 1)),
            ClientMessage.Play(keyword = "庆\u0007余年"),
            ClientMessage.Play(cardNodeId = "card-1"),
            ClientMessage.Play(cardNodeId = "0.2.0", episode = 0),
            ClientMessage.Play(cardNodeId = "0.2.0", episode = 501),
            ClientMessage.Play(cardNodeId = "0.2.0", cardTitle = "x".repeat(301)),
        ).forEach { message ->
            ws.sendClientMessage(message)
            assertIs<ServerMessage.Error>(ws.receiveMessage())
        }

        assertTrue(device.actions.isEmpty())
        assertTrue(search.searchedKeywords.isEmpty())
        ws.close()
    }

    @Test
    fun `播放控制动作映射到固定按键并返回媒体状态`() = testApplication {
        val device = playbackDevice(
            DeviceScript(mediaStates = listOf(MediaState(playbackState = PlaybackState.IDLE))),
        )
        val controller = startAgent(
            deviceGateway = device,
            playbackOrchestratorPort = orchestrator(device, FakeSearchGateway()),
        )
        val ws = openPlaybackSession(controller)

        suspend fun send(action: String): ServerMessage.PlaybackState {
            ws.sendClientMessage(ClientMessage.PlaybackAction(action))
            return assertIs<ServerMessage.PlaybackState>(ws.receiveMessage())
        }

        val pause = send(PlaybackActionNames.PLAY_PAUSE)
        assertTrue(pause.state.success)
        assertEquals("control", pause.state.step)
        assertEquals("idle", pause.state.mediaState?.playbackState)

        send(PlaybackActionNames.VOLUME_UP)
        send(PlaybackActionNames.VOLUME_DOWN)
        send(PlaybackActionNames.FAST_FORWARD)
        send(PlaybackActionNames.BACK)

        assertEquals(
            listOf(
                com.ohmytv.core.device.Key.MEDIA_PLAY_PAUSE,
                com.ohmytv.core.device.Key.VOLUME_UP,
                com.ohmytv.core.device.Key.VOLUME_DOWN,
                com.ohmytv.core.device.Key.MEDIA_FAST_FORWARD,
                com.ohmytv.core.device.Key.BACK,
            ),
            device.actions.filterIsInstance<DeviceAction.PressKey>().map { it.key },
        )
        ws.close()
    }

    @Test
    fun `媒体会话暂停后消失时用最近已知状态回执暂停和继续`() = testApplication {
        val device = playbackDevice(
            DeviceScript(
                observations = listOf(searchObservation(), detailObservation()),
                mediaStates = listOf(
                    MediaState(playbackState = PlaybackState.PLAYING),
                    MediaState(playbackState = PlaybackState.IDLE),
                    MediaState(playbackState = PlaybackState.IDLE),
                ),
            ),
        )
        val search = FakeSearchGateway().apply { enqueueSuccess(3, 32, cards()) }
        val controller = startAgent(
            deviceGateway = device,
            searchGateway = search,
            playbackOrchestratorPort = orchestrator(device, search),
        )
        val ws = openPlaybackSession(controller)

        ws.sendClientMessage(ClientMessage.Play(keyword = "庆余年", episode = 1, fullscreen = false))
        ws.receivePlaybackUntilDone()

        ws.sendClientMessage(ClientMessage.PlaybackAction(PlaybackActionNames.PLAY_PAUSE))
        val paused = assertIs<ServerMessage.PlaybackState>(ws.receiveMessage()).state
        assertEquals("paused", paused.mediaState?.playbackState)

        ws.sendClientMessage(ClientMessage.PlaybackAction(PlaybackActionNames.PLAY_PAUSE))
        val resumed = assertIs<ServerMessage.PlaybackState>(ws.receiveMessage()).state
        assertEquals("playing", resumed.mediaState?.playbackState)
        ws.close()
    }

    @Test
    fun `不支持的播放控制动作被拒绝`() = testApplication {
        val device = ScriptedDeviceGateway()
        val controller = startAgent(
            deviceGateway = device,
            playbackOrchestratorPort = orchestrator(device, FakeSearchGateway()),
        )
        val ws = openPlaybackSession(controller)

        ws.sendClientMessage(ClientMessage.PlaybackAction("shell"))
        assertIs<ServerMessage.Error>(ws.receiveMessage())

        ws.sendClientMessage(ClientMessage.PlaybackAction(""))
        assertIs<ServerMessage.Error>(ws.receiveMessage())
        assertTrue(device.actions.isEmpty())
        ws.close()
    }

    @Test
    fun `播放状态不包含播放地址或运行时凭证`() = testApplication {
        val secret = "https://example.test/secret/index.m3u8?token=hidden"
        val device = playbackDevice(
            DeviceScript(
                observations = listOf(
                    searchObservation(),
                    searchObservation(),
                    PlaybackServerFixtures.detailObservation(
                        title = "庆余年 $secret",
                        source = "来源 $secret",
                    ),
                    PlaybackServerFixtures.detailObservation(
                        title = "庆余年 $secret",
                        source = "来源 $secret",
                    ),
                ),
                mediaStates = listOf(MediaState(playbackState = PlaybackState.PLAYING)),
            ),
        )
        val search = FakeSearchGateway().apply {
            enqueue(
                SearchOutcome(
                    success = true,
                    resultCount = 1,
                    totalSources = 1,
                    cards = listOf(SearchCard("庆余年 $secret", "来源 $secret", "token=hidden", "0.2.0")),
                    source = SearchSource.REMOTE,
                ),
            )
        }
        val controller = startAgent(
            deviceGateway = device,
            searchGateway = search,
            playbackOrchestratorPort = orchestrator(device, search),
        )
        val ws = openPlaybackSession(controller)

        ws.sendClientMessage(ClientMessage.Play(keyword = "庆余年", episode = 1, fullscreen = false))
        val messages = ws.receivePlaybackUntilDone()
        val payload = messages.joinToString("\n") {
            ProtocolJson.encodeToString(ServerMessage.serializer(), it)
        }

        assertFalse(payload.contains("m3u8"))
        assertFalse(payload.contains("token=hidden"))
        assertFalse(payload.contains("example.test"))
        ws.close()
    }

    @Test
    fun `网页包含播放入口播放状态区和播放控制按钮`() = testApplication {
        startAgent()

        val page = pairingClient().get("/")

        assertEquals(HttpStatusCode.OK, page.status)
        val body = webBundle()
        assertTrue(body.contains("正在播放"))
        assertTrue(body.contains("退出全屏"))
        assertTrue(body.contains("暂停"))
        assertTrue(body.contains("音量加"))
        assertTrue(body.contains("音量减"))
        assertTrue(body.contains("回到主页"))
    }

    @Test
    fun `连接关闭后播放编排继续执行`() = testApplication {
        val slowDevice = SlowObserveGateway(
            playbackDevice(
                DeviceScript(observations = listOf(searchObservation(), detailObservation())),
            ),
        )
        val search = FakeSearchGateway().apply {
            enqueue(
                SearchOutcome(
                    success = true,
                    resultCount = 3,
                    totalSources = 32,
                    cards = cards(),
                    source = SearchSource.REMOTE,
                ),
            )
        }
        val controller = startAgent(
            deviceGateway = slowDevice,
            searchGateway = search,
            playbackOrchestratorPort = orchestrator(slowDevice, search),
        )
        val ws = openPlaybackSession(controller)

        ws.sendClientMessage(ClientMessage.Play(keyword = "庆余年", episode = 1, fullscreen = false))
        assertIs<ServerMessage.State>(ws.receiveMessage())
        withTimeout(2_000) { slowDevice.observing.await() }
        ws.close()

        // 播放任务挂在设备上：连接断开只是没人收进度，任务槽仍被占用且没有被取消。
        assertTrue(controller.activeDeviceTaskOwner() != null)
        slowDevice.release.complete(Unit)
        withTimeout(10_000) {
            while (controller.activeDeviceTaskOwner() != null) {
                delay(20)
            }
        }
        assertFalse(slowDevice.cancelled.isCompleted)
    }

    /** 在观测上阻塞的设备：断线后是否继续由测试显式放行决定。 */
    private class SlowObserveGateway(
        private val delegate: DeviceGateway,
    ) : DeviceGateway by delegate {
        val cancelled = CompletableDeferred<Unit>()
        val observing = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()

        override suspend fun observe(): Observation {
            observing.complete(Unit)
            try {
                release.await()
            } catch (error: CancellationException) {
                cancelled.complete(Unit)
                throw error
            }
            return delegate.observe()
        }
    }

    private fun playbackDevice(script: DeviceScript): ScriptedDeviceGateway =
        ScriptedDeviceGateway(
            script = script,
            deviceStatus = FakeDeviceGateway.DEFAULT_STATUS.copy(
                capabilities = FakeDeviceGateway.DEFAULT_STATUS.capabilities.copy(
                    mediaState = true,
                    screenshot = true,
                    dumpUi = true,
                ),
            ),
        )

    private fun orchestrator(
        device: DeviceGateway,
        search: FakeSearchGateway,
        config: PlaybackConfig = PlaybackConfig(
            detailTimeoutMs = 2_000L,
            verifyTimeoutMs = 2_000L,
            pollIntervalMs = 400L,
            fullscreenTimeoutMs = 1_000L,
            overallTimeoutMs = 20_000L,
            sourceFallbackEnabled = true,
        ),
    ): PlaybackOrchestrator = PlaybackOrchestrator(
        device = device,
        searchGateway = search,
        clock = FakeClock(),
        config = config,
    )

    private suspend fun io.ktor.server.testing.ApplicationTestBuilder.openPlaybackSession(
        controller: TvAgentController,
    ): DefaultClientWebSocketSession {
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())
        return ws
    }

    private suspend fun DefaultClientWebSocketSession.receivePlaybackUntilDone(
        expectDone: Boolean = true,
    ): List<ServerMessage> = withTimeout(10_000) {
        val messages = mutableListOf<ServerMessage>()
        while (true) {
            val message = receiveMessage()
            messages += message
            if (message is ServerMessage.TaskDone) {
                break
            }
            if (!expectDone && message is ServerMessage.PlaybackState && !message.state.success) {
                break
            }
        }
        messages
    }

    private fun cards(): List<SearchCard> = listOf(
        SearchCard("庆余年", "玩偶哥哥┃4K弹幕", "全36集", "0.2.0"),
        SearchCard("庆余年 第二季", "热播┃多线", "全36集", "0.2.1"),
        SearchCard("庆余年 特辑", "玩偶哥哥┃4K弹幕", "纪录片", "0.2.2"),
    )

    private fun searchObservation() = PlaybackServerFixtures.searchObservation(cards())
    private fun realSearchOnlyObservation() = PlaybackServerFixtures.searchObservation(cards())
    private fun detailObservation() = PlaybackServerFixtures.detailObservation()
}
