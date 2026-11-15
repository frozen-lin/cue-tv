package com.ohmytv.server

import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.Screenshot
import com.ohmytv.core.playback.PlaybackConfig
import com.ohmytv.core.apps.tvbox.playback.PlaybackOrchestrator
import com.ohmytv.core.search.SearchCard
import com.ohmytv.core.search.SearchOutcome
import com.ohmytv.core.search.SearchSource
import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.ProtocolJson
import com.ohmytv.protocol.ServerMessage
import com.ohmytv.testkit.DeviceAction
import com.ohmytv.testkit.DeviceScript
import com.ohmytv.testkit.FakeClock
import com.ohmytv.testkit.FakeSearchGateway
import com.ohmytv.testkit.ScriptedDeviceGateway
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.server.testing.testApplication
import io.ktor.websocket.close
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SourceFallbackCommandTest {

    @Test
    fun `换源进度推送到网页并显示尝试来源和最终来源`() = testApplication {
        val secret = "token=hidden"
        val device = ScriptedDeviceGateway(
            script = DeviceScript(
                observations = listOf(
                    PlaybackServerFixtures.searchObservation(cards()),
                    PlaybackServerFixtures.detailObservation(
                        source = "来源：热播 $secret",
                        quickSearch = true,
                    ),
                    PlaybackServerFixtures.detailObservation(
                        source = "来源：热播 $secret",
                        quickSearch = true,
                        playerVisible = true,
                        fullscreen = true,
                    ),
                    PlaybackServerFixtures.detailObservation(
                        source = "来源：热播 $secret",
                        quickSearch = true,
                        playerVisible = true,
                        fullscreen = true,
                    ),
                    PlaybackServerFixtures.detailObservation(
                        source = "来源：热播 $secret",
                        quickSearch = true,
                    ),
                    PlaybackServerFixtures.quickSearchObservation(
                        listOf("热播 $secret", "玩偶哥哥┃4K弹幕"),
                    ),
                    PlaybackServerFixtures.detailObservation(
                        source = "来源：玩偶哥哥┃4K弹幕",
                        quickSearch = true,
                    ),
                ),
                mediaStates = listOf(
                    MediaState(playbackState = PlaybackState.IDLE),
                    MediaState(playbackState = PlaybackState.IDLE),
                    MediaState(playbackState = PlaybackState.PLAYING, positionMs = 1_000L),
                ),
                screenshots = listOf(
                    Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = true),
                ),
            ),
            deviceStatus = com.ohmytv.testkit.FakeDeviceGateway.DEFAULT_STATUS.copy(
                capabilities = com.ohmytv.testkit.FakeDeviceGateway.DEFAULT_STATUS.capabilities.copy(
                    mediaState = true,
                    screenshot = true,
                ),
            ),
        )
        val search = FakeSearchGateway().apply { enqueueSuccess(1, 32, cards()) }
        val controller = startAgent(
            deviceGateway = device,
            searchGateway = search,
            playbackOrchestratorPort = PlaybackOrchestrator(
                device = device,
                searchGateway = search,
                clock = FakeClock(),
                config = PlaybackConfig(
                    detailTimeoutMs = 2_000L,
                    verifyTimeoutMs = 1_200L,
                    pollIntervalMs = 400L,
                    fullscreenTimeoutMs = 1_000L,
                    overallTimeoutMs = 20_000L,
                    maxSources = 3,
                    sourceAttemptTimeoutMs = 3_000L,
                    fallbackOverallTimeoutMs = 30_000L,
                    sourceFallbackEnabled = true,
                ),
            ),
        )
        val ws = openPlaybackSession(controller)

        ws.sendClientMessage(ClientMessage.Play(keyword = "庆余年", episode = 1, fullscreen = false))
        val messages = ws.receiveUntilDone()

        val states = messages.filterIsInstance<ServerMessage.PlaybackState>().map { it.state }
        assertTrue(states.any { it.step == "switching_source" })
        val done = states.last()
        assertEquals("done", done.step)
        assertTrue(done.success)
        assertEquals("玩偶哥哥┃4K弹幕", done.finalSource)
        assertEquals(2, done.attemptedSources.size)
        assertEquals("BLACK_SCREEN", done.attemptedSources[0].reason)
        assertTrue(done.attemptedSources[1].success)
        assertEquals("玩偶哥哥┃4K弹幕", done.attemptedSources[1].source)
        assertTrue(messages.last() is ServerMessage.TaskDone)

        val payload = messages.joinToString("\n") {
            ProtocolJson.encodeToString(ServerMessage.serializer(), it)
        }
        assertFalse(payload.contains(secret))
        assertFalse(payload.contains("m3u8"))
        assertFalse(payload.contains("example.test"))

        val taps = device.actions.filterIsInstance<DeviceAction.Tap>()
        assertTrue(taps.any { it.nodeId == "0.10" })
        assertTrue(taps.any { it.nodeId == "0.2.1" })
        assertTrue(taps.none { it.nodeId == "0.11" })
        assertTrue(device.actions.contains(DeviceAction.PressKey(Key.BACK, 1)))
        ws.close()
    }

    @Test
    fun `所有来源失败时网页收到明确错误码`() = testApplication {
        val device = ScriptedDeviceGateway(
            script = DeviceScript(
                observations = listOf(
                    PlaybackServerFixtures.searchObservation(cards()),
                    PlaybackServerFixtures.detailObservation(
                        source = "来源：热播┃多线",
                        quickSearch = true,
                    ),
                    PlaybackServerFixtures.detailObservation(
                        source = "来源：热播┃多线",
                        quickSearch = true,
                        playerVisible = true,
                        fullscreen = true,
                    ),
                    PlaybackServerFixtures.detailObservation(
                        source = "来源：热播┃多线",
                        quickSearch = true,
                        playerVisible = true,
                        fullscreen = true,
                    ),
                    PlaybackServerFixtures.detailObservation(
                        source = "来源：热播┃多线",
                        quickSearch = true,
                    ),
                    PlaybackServerFixtures.quickSearchEmptyObservation(),
                ),
                mediaStates = listOf(
                    MediaState(playbackState = PlaybackState.IDLE),
                    MediaState(playbackState = PlaybackState.IDLE),
                ),
                screenshots = listOf(Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = true)),
            ),
            deviceStatus = com.ohmytv.testkit.FakeDeviceGateway.DEFAULT_STATUS.copy(
                capabilities = com.ohmytv.testkit.FakeDeviceGateway.DEFAULT_STATUS.capabilities.copy(
                    mediaState = true,
                    screenshot = true,
                ),
            ),
        )
        val search = FakeSearchGateway().apply { enqueueSuccess(1, 32, cards()) }
        val controller = startAgent(
            deviceGateway = device,
            searchGateway = search,
            playbackOrchestratorPort = PlaybackOrchestrator(
                device = device,
                searchGateway = search,
                clock = FakeClock(),
                config = PlaybackConfig(
                    detailTimeoutMs = 2_000L,
                    verifyTimeoutMs = 1_200L,
                    pollIntervalMs = 400L,
                    fullscreenTimeoutMs = 1_000L,
                    overallTimeoutMs = 20_000L,
                    maxSources = 3,
                    sourceAttemptTimeoutMs = 3_000L,
                    fallbackOverallTimeoutMs = 30_000L,
                    sourceFallbackEnabled = true,
                ),
            ),
        )
        val ws = openPlaybackSession(controller)

        ws.sendClientMessage(ClientMessage.Play(keyword = "庆余年", episode = 1, fullscreen = false))
        val messages = ws.receiveUntilDone(expectDone = false)

        val final = messages.filterIsInstance<ServerMessage.PlaybackState>().last().state
        assertFalse(final.success)
        assertEquals("NO_USABLE_SOURCE", final.errorCode)
        assertEquals(1, final.attemptedSources.size)
        assertTrue(final.suggestion.orEmpty().isNotEmpty())
        ws.close()
    }

    private suspend fun io.ktor.server.testing.ApplicationTestBuilder.openPlaybackSession(
        controller: TvAgentController,
    ): DefaultClientWebSocketSession {
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())
        return ws
    }

    private suspend fun DefaultClientWebSocketSession.receiveUntilDone(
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
        SearchCard("庆余年", "热播┃多线", "全36集", "0.2.0"),
    )
}
