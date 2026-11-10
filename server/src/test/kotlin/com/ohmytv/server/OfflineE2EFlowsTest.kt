package com.ohmytv.server

import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationGate
import com.ohmytv.core.agent.AgentConfirmationRequest
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.LlmMessage
import com.ohmytv.core.llm.LlmRequest
import com.ohmytv.core.llm.LlmResponse
import com.ohmytv.core.llm.LlmToolCall
import com.ohmytv.core.playback.PlaybackRequest
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.core.playback.PlaybackRunner
import com.ohmytv.core.playback.PlaybackStep
import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.PlaybackActionNames
import com.ohmytv.protocol.ServerMessage
import com.ohmytv.testkit.DeviceAction
import com.ohmytv.testkit.DeviceScript
import com.ohmytv.testkit.FakeDeviceGateway
import com.ohmytv.testkit.FakeLlm
import com.ohmytv.testkit.ScriptedDeviceGateway
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.server.testing.testApplication
import io.ktor.websocket.close
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * 关键流程的离线 E2E：危险确认、弹窗关闭、播放控制、取消和多轮追加指令。
 *
 * 全部通过真实 WebSocket 边界驱动，断言只依赖协议消息和假设备动作序列。
 */
class OfflineE2EFlowsTest {

    @Test
    fun `危险操作允许拒绝与超时都通过 WebSocket 边界验证`() = testApplication {
        val device = FakeDeviceGateway(observation = paymentPage())
        val llm = FakeLlm().apply {
            repeat(3) {
                enqueue(
                    toolResponse("observe"),
                    toolResponse("tap", """{"nodeId":"0.1"}"""),
                    toolResponse("finish", """{"success":true,"summary":"已完成"}"""),
                )
            }
        }
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            config = flowConfig(confirmationTimeout = 120L),
            localConfirmationGate = ScriptedLocalGate(
                AgentConfirmationDecision.APPROVED,
                AgentConfirmationDecision.APPROVED,
                AgentConfirmationDecision.TIMEOUT,
            ),
        )
        val ws = openE2ESession(controller)

        val cases = listOf(
            ConfirmationCase(expected = "approved", approve = true),
            ConfirmationCase(expected = "denied", approve = false),
            ConfirmationCase(expected = "timeout", approve = null),
        )
        cases.forEach { case ->
            val tapsBefore = device.actions.count { it is DeviceAction.Tap }
            ws.sendClientMessage(ClientMessage.Text(E2E_TASK_TEXT))
            val messages = ws.receiveAgentFlow { request ->
                if (case.approve != null) {
                    ws.sendClientMessage(ClientMessage.Confirm(request.id, case.approve))
                }
            }

            val result = messages.filterIsInstance<ServerMessage.ConfirmResult>().single()
            assertEquals(case.expected, result.result)
            assertEquals(case.approve == true, result.approved)
            val tapsAfter = device.actions.count { it is DeviceAction.Tap }
            if (case.approve == true) {
                assertEquals(tapsBefore + 1, tapsAfter, "允许后应执行一次设备动作")
            } else {
                assertEquals(tapsBefore, tapsAfter, "拒绝或超时后不得执行设备动作")
            }
            assertIs<ServerMessage.TaskDone>(messages.last())
        }
        ws.close()
    }

    @Test
    fun `广告更新和评分弹窗自动关闭且不触发确认`() = testApplication {
        val device = ScriptedDeviceGateway(deviceStatus = E2EFixtures.deviceStatus)
        val llm = FakeLlm()
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            config = flowConfig(),
        )
        val ws = openE2ESession(controller)

        val popups = listOf(
            PopupCase(marker = "广告", closeLabel = "关闭"),
            PopupCase(marker = "发现新版本", closeLabel = "暂不更新"),
            PopupCase(marker = "给个好评", closeLabel = "以后再说"),
        )
        popups.forEach { popup ->
            device.reset(
                DeviceScript(
                    observations = listOf(
                        popupObservation(popup),
                        normalObservation(),
                        normalObservation(),
                        normalObservation(),
                    ),
                ),
            )
            llm.enqueue(
                toolResponse("observe"),
                toolResponse("tap", """{"nodeId":"0.1"}"""),
                toolResponse("finish", """{"success":true,"summary":"已完成"}"""),
            )
            val actionStart = device.actions.size

            ws.sendClientMessage(ClientMessage.Text(E2E_TASK_TEXT))
            val messages = ws.receiveAgentFlow()
            val actions = device.actions.drop(actionStart)

            assertEquals(0, messages.count { it is ServerMessage.ConfirmRequest })
            assertEquals(
                listOf("0.9", "0.1"),
                actions.filterIsInstance<DeviceAction.Tap>().map { it.nodeId },
                "应先关闭弹窗，再执行 Agent 动作",
            )
            assertIs<ServerMessage.TaskDone>(messages.last())
        }
        ws.close()
    }

    @Test
    fun `暂停继续与音量控制映射到固定按键`() = testApplication {
        val device = ScriptedDeviceGateway(
            script = DeviceScript(
                mediaStates = listOf(
                    MediaState(playbackState = PlaybackState.PLAYING),
                    MediaState(playbackState = PlaybackState.PAUSED),
                    MediaState(playbackState = PlaybackState.PLAYING),
                    MediaState(playbackState = PlaybackState.PLAYING),
                ),
            ),
            deviceStatus = E2EFixtures.deviceStatus,
        )
        val controller = startAgent(
            deviceGateway = device,
            config = flowConfig(),
        )
        val ws = openE2ESession(controller)

        val actions = listOf(
            PlaybackActionNames.PLAY_PAUSE,
            PlaybackActionNames.PLAY_PAUSE,
            PlaybackActionNames.VOLUME_UP,
            PlaybackActionNames.VOLUME_DOWN,
        )
        actions.forEach { action ->
            ws.sendClientMessage(ClientMessage.PlaybackAction(action))
            val state = assertIs<ServerMessage.PlaybackState>(ws.receiveMessage()).state
            assertTrue(state.success)
            assertEquals("control", state.step)
        }

        assertEquals(
            listOf(
                Key.MEDIA_PLAY_PAUSE,
                Key.MEDIA_PLAY_PAUSE,
                Key.VOLUME_UP,
                Key.VOLUME_DOWN,
            ),
            device.actions.filterIsInstance<DeviceAction.PressKey>().map { it.key },
        )
        ws.close()
    }

    @Test
    fun `取消任务后不再执行动作且返回取消状态`() = testApplication {
        val device = FakeDeviceGateway(observation = page("播放页"))
        val controller = startAgent(
            deviceGateway = device,
            llmClient = SlowLlm(),
            config = flowConfig(),
        )
        val ws = openE2ESession(controller)

        ws.sendClientMessage(ClientMessage.Text(E2E_TASK_TEXT))
        assertIs<ServerMessage.State>(ws.receiveMessage())
        assertIs<ServerMessage.State>(ws.receiveMessage())
        ws.sendClientMessage(ClientMessage.Cancel)

        val messages = withTimeout(5_000) {
            val received = mutableListOf<ServerMessage>()
            while (true) {
                val message = ws.receiveMessage()
                received += message
                if (message is ServerMessage.State && message.state == "cancelled") {
                    break
                }
            }
            received
        }

        assertTrue(messages.any { it is ServerMessage.State && it.state == "cancelled" })
        assertTrue(messages.none { it is ServerMessage.TaskDone })
        assertTrue(device.actions.none { it is DeviceAction.Tap })
        ws.close()
    }

    @Test
    fun `多轮追加指令可以播放第三集并暂停`() = testApplication {
        val device = FakeDeviceGateway(observation = page("播放页"))
        val runner = RecordingRunner(playbackSuccess(episode = 1))
        val llm = FakeLlm().apply {
            enqueue(
                toolResponse("play", """{"keyword":"庆余年","episode":1}"""),
                toolResponse(
                    "finish",
                    """{"success":true,"summary":"已播放第一集","title":"庆余年","episode":1}""",
                ),
                toolResponse("play", """{"keyword":"庆余年","episode":3}"""),
                toolResponse(
                    "finish",
                    """{"success":true,"summary":"已播放第三集","title":"庆余年","episode":3}""",
                ),
                toolResponse("playback_action", """{"action":"play_pause"}"""),
                toolResponse("finish", """{"success":true,"summary":"已暂停"}"""),
            )
        }
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            playbackRunner = runner,
            config = flowConfig(),
        )
        val ws = openE2ESession(controller)

        ws.sendClientMessage(ClientMessage.Text(E2E_TASK_TEXT))
        assertIs<ServerMessage.TaskDone>(ws.receiveAgentFlow().last())

        ws.sendClientMessage(ClientMessage.Text("播放第三集"))
        assertIs<ServerMessage.TaskDone>(ws.receiveAgentFlow().last())

        ws.sendClientMessage(ClientMessage.Text("暂停"))
        assertIs<ServerMessage.TaskDone>(ws.receiveAgentFlow().last())

        assertEquals(3, runner.requests.last().episode)
        val secondTurn = llm.requests.first { request ->
            request.messages.any { it.content?.contains("播放第三集") == true }
        }
        assertTrue(secondTurn.messages.any { it.content?.contains("庆余年") == true })
        assertTrue(secondTurn.messages.any { it.content?.contains("第 1 集") == true })
        assertTrue(
            device.actions.any {
                it is DeviceAction.PressKey && it.key == Key.MEDIA_PLAY_PAUSE
            },
        )
        ws.close()
    }

    private data class ConfirmationCase(val expected: String, val approve: Boolean?)

    private data class PopupCase(val marker: String, val closeLabel: String)

    private fun flowConfig(confirmationTimeout: Long = 500L): TvAgentConfig = TvAgentConfig(
        authTimeoutMillis = 1_000L,
        targetPackageName = "com.huawei.himovceie",
        agentPlannerEnabled = false,
        agentNotetakerEnabled = false,
        agentMaxSteps = 10,
        agentTimeoutMillis = 30_000L,
        agentLlmTimeoutMillis = 5_000L,
        agentConfirmationTimeoutMillis = confirmationTimeout,
        cacheEnabled = false,
    )

    private fun toolResponse(name: String, arguments: String = "{}"): LlmResponse = LlmResponse(
        message = LlmMessage(
            role = "assistant",
            content = "执行 $name",
            toolCalls = listOf(LlmToolCall(id = "call-$name", name = name, argumentsJson = arguments)),
        ),
        finishReason = "tool_calls",
    )

    private fun page(text: String): Observation = Observation(
        packageName = "com.huawei.himovceie",
        nodes = listOf(
            UiNode(nodeId = "0.0", text = text, bounds = Bounds(0, 0, 200, 100)),
        ),
    )

    private fun paymentPage(): Observation = Observation(
        packageName = "com.huawei.himovceie",
        nodes = listOf(
            UiNode(
                nodeId = "0.1",
                text = "立即购买",
                bounds = Bounds(0, 0, 200, 100),
                clickable = true,
            ),
        ),
    )

    private fun popupObservation(popup: PopupCase): Observation = Observation(
        packageName = "com.huawei.himovceie",
        nodes = listOf(
            UiNode(nodeId = "0.0", text = popup.marker, bounds = Bounds(0, 0, 400, 100)),
            UiNode(
                nodeId = "0.9",
                text = popup.closeLabel,
                bounds = Bounds(0, 100, 200, 200),
                clickable = true,
            ),
        ),
    )

    private fun normalObservation(): Observation = Observation(
        packageName = "com.huawei.himovceie",
        nodes = listOf(
            UiNode(
                nodeId = "0.1",
                text = "播放",
                bounds = Bounds(0, 0, 200, 100),
                clickable = true,
            ),
        ),
    )

    private class RecordingRunner(
        private val result: PlaybackResult,
    ) : PlaybackRunner {
        val requests = mutableListOf<PlaybackRequest>()

        override suspend fun play(
            request: PlaybackRequest,
            isActive: () -> Boolean,
        ): PlaybackResult {
            requests += request
            return result
        }
    }

    private class SlowLlm(private val delayMs: Long = 5_000L) : LlmClient {
        override suspend fun complete(request: LlmRequest): LlmResponse {
            delay(delayMs)
            return LlmResponse(message = LlmMessage(role = "assistant", content = "{}"))
        }
    }

    /** 按顺序返回预设的电视本地确认结果，模拟电视端确认层。 */
    private class ScriptedLocalGate(
        vararg decisions: AgentConfirmationDecision,
    ) : AgentConfirmationGate {
        private val queue = ArrayDeque(decisions.toList())

        override suspend fun requestConfirmation(request: AgentConfirmationRequest): Boolean =
            requestDecision(request) == AgentConfirmationDecision.APPROVED

        override suspend fun requestDecision(
            request: AgentConfirmationRequest,
        ): AgentConfirmationDecision = synchronized(this) {
            queue.removeFirstOrNull() ?: AgentConfirmationDecision.DENIED
        }
    }

    private fun playbackSuccess(episode: Int): PlaybackResult = PlaybackResult(
        success = true,
        step = PlaybackStep.DONE,
        title = "庆余年",
        source = "玩偶哥哥",
        episode = episode,
        mediaState = MediaState(playbackState = PlaybackState.PLAYING),
    )
}
