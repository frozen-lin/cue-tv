package com.ohmytv.server

import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationGate
import com.ohmytv.core.agent.AgentConfirmationRequest
import com.ohmytv.core.agent.AgentErrorCode
import com.ohmytv.core.audit.AuditEventType
import com.ohmytv.core.audit.InMemoryAuditLogger
import com.ohmytv.core.device.ActionResult
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.LlmErrorCode
import com.ohmytv.core.llm.LlmException
import com.ohmytv.core.llm.LlmMessage
import com.ohmytv.core.llm.LlmRequest
import com.ohmytv.core.llm.LlmResponse
import com.ohmytv.core.llm.LlmToolCall
import com.ohmytv.core.playback.PlaybackRequest
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.core.playback.PlaybackRunner
import com.ohmytv.core.playback.PlaybackStep
import com.ohmytv.core.search.SearchCard
import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.DeviceActionNames
import com.ohmytv.protocol.ServerMessage
import com.ohmytv.testkit.DeviceAction
import com.ohmytv.testkit.DeviceScript
import com.ohmytv.testkit.FakeDeviceGateway
import com.ohmytv.testkit.FakeLlm
import com.ohmytv.testkit.FakeSearchGateway
import com.ohmytv.testkit.ScriptedDeviceGateway
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.websocket.close
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AgentCommandTest : AgentCommandTestSupport() {
    @Test
    fun `正常流程完成观察启动搜索播放并返回完成摘要`() = testApplication {
        val device = ScriptedDeviceGateway(
            script = DeviceScript(
                observations = listOf(
                    page("桌面"),
                    page("桌面已启动"),
                    page("搜索页"),
                    page("详情页"),
                    page("播放页"),
                ),
            ),
        )
        val search = FakeSearchGateway().apply {
            enqueueSuccess(3, 32, listOf(SearchCard("庆余年", "玩偶哥哥", "全 36 集", "0.2.0")))
        }
        val runner = RecordingRunner()
        val llm = FakeLlm().apply {
            enqueue(
                textResponse(
                    """{"thought":"先观察","completed":[],"plan":["观察","启动","搜索","播放","完成"]}""",
                ),
                toolResponse("observe"),
                toolResponse("launch_app", """{"packageName":"com.huawei.himovceie"}"""),
                toolResponse("search", """{"keyword":"庆余年"}"""),
                toolResponse("play", """{"keyword":"庆余年","episode":1}"""),
                toolResponse(
                    "finish",
                    """{"success":true,"summary":"已开始播放庆余年","title":"庆余年","episode":1}""",
                ),
            )
        }
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            searchGateway = search,
            playbackRunner = runner,
            config = agentConfig(planner = true),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = ws.receiveAgent()

        assertTrue(messages.any { it is ServerMessage.State && it.state == "received" })
        assertTrue(messages.any { it is ServerMessage.State && it.state == "running" })
        val steps = messages.filterIsInstance<ServerMessage.AgentStep>()
        assertTrue(steps.any { it.tool == "observe" })
        assertTrue(steps.any { it.tool == "launch_app" })
        assertTrue(steps.any { it.tool == "search" })
        assertTrue(steps.any { it.tool == "play" })
        assertTrue(steps.any { it.tool == "finish" })
        val done = assertIs<ServerMessage.TaskDone>(messages.last())
        assertTrue(done.summary.contains("庆余年"))
        assertTrue(device.actions.contains(DeviceAction.LaunchApp("com.huawei.himovceie")))
        assertEquals(listOf("庆余年"), search.searchedKeywords)
        assertEquals(1, runner.requests.first().episode)
        assertEquals(6, llm.requests.size)
        ws.close()
    }


    @Test
    fun `ask_user 暂停并通过网页回答后继续任务`() = testApplication {
        val device = FakeDeviceGateway(observation = page("首页"))
        val llm = FakeLlm().apply {
            enqueue(
                toolResponse("ask_user", """{"question":"看第几集？"}"""),
                toolResponse("finish", """{"success":true,"summary":"已按回答完成"}"""),
            )
        }
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            config = agentConfig(),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = mutableListOf<ServerMessage>()
        withTimeout(5_000) {
            while (true) {
                val message = ws.receiveMessage()
                messages += message
                if (message is ServerMessage.QuestionRequest) {
                    ws.sendClientMessage(ClientMessage.Answer(message.id, "第三集"))
                }
                if (message is ServerMessage.TaskDone || message is ServerMessage.Error) {
                    break
                }
            }
        }

        assertTrue(messages.any { it is ServerMessage.QuestionRequest })
        val done = assertIs<ServerMessage.TaskDone>(messages.last())
        assertTrue(done.summary.contains("已按回答完成"))
        assertEquals(2, llm.requests.size)
        ws.close()
    }

    @Test
    fun `ask_user 超时返回结构化错误`() = testApplication {
        val device = FakeDeviceGateway(observation = page("首页"))
        val llm = FakeLlm().apply {
            enqueue(toolResponse("ask_user", """{"question":"看第几集？"}"""))
        }
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            config = agentConfig(questionTimeout = 100L),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = ws.receiveAgentFlow()

        val error = assertIs<ServerMessage.Error>(messages.last())
        assertEquals(AgentErrorCode.USER_INPUT_TIMEOUT.name, error.code)
        ws.close()
    }

    @Test
    fun `取消任务后返回 cancelled 且不产生完成消息`() = testApplication {
        val device = FakeDeviceGateway(observation = page("首页"))
        val llm = SlowLlm()
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            config = agentConfig(),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        assertIs<ServerMessage.State>(ws.receiveMessage())
        assertIs<ServerMessage.State>(ws.receiveMessage())
        ws.sendClientMessage(ClientMessage.Cancel)

        val messages = mutableListOf<ServerMessage>()
        withTimeout(5_000) {
            while (true) {
                val message = ws.receiveMessage()
                messages += message
                if (message is ServerMessage.State && message.state == "cancelled") {
                    break
                }
            }
        }

        assertTrue(messages.any { it is ServerMessage.State && it.state == "cancelled" })
        assertTrue(messages.none { it is ServerMessage.TaskDone })
        ws.close()
    }

    @Test
    fun `LLM 401 返回结构化错误`() = testApplication {
        val controller = startAgent(
            deviceGateway = FakeDeviceGateway(observation = page("首页")),
            llmClient = FailingLlm(LlmErrorCode.UNAUTHORIZED),
            config = agentConfig(),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = ws.receiveAgent()

        val error = assertIs<ServerMessage.Error>(messages.last())
        assertEquals("LLM_UNAUTHORIZED", error.code)
        ws.close()
    }

    @Test
    fun `LLM 超时返回结构化错误`() = testApplication {
        val controller = startAgent(
            deviceGateway = FakeDeviceGateway(observation = page("首页")),
            llmClient = SlowLlm(),
            config = agentConfig(llmTimeout = 100L),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = ws.receiveAgent()

        val error = assertIs<ServerMessage.Error>(messages.last())
        assertEquals("LLM_TIMEOUT", error.code)
        ws.close()
    }

    @Test
    fun `不支持工具调用时回退到 JSON 解析`() = testApplication {
        val llm = UnsupportedThenJsonLlm()
        val controller = startAgent(
            deviceGateway = FakeDeviceGateway(observation = page("首页")),
            llmClient = llm,
            config = agentConfig(),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = ws.receiveAgent()

        assertIs<ServerMessage.TaskDone>(messages.last())
        assertTrue(llm.requests[0].tools.isNotEmpty())
        assertTrue(llm.requests[1].tools.isEmpty())
        ws.close()
    }

    @Test
    fun `连续三次界面无变化停止`() = testApplication {
        val device = FakeDeviceGateway(observation = page("首页"))
        val llm = FakeLlm().apply {
            enqueue(
                toolResponse("tap", """{"nodeId":"0.0"}"""),
                toolResponse("tap", """{"nodeId":"0.0"}"""),
                toolResponse("tap", """{"nodeId":"0.0"}"""),
            )
        }
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            config = agentConfig(),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = ws.receiveAgent()

        val error = assertIs<ServerMessage.Error>(messages.last())
        assertEquals("NO_PROGRESS", error.code)
        assertEquals(3, device.actions.count { it is DeviceAction.Tap })
        ws.close()
    }

    @Test
    fun `连续三次同类失败停止`() = testApplication {
        val device = ScriptedDeviceGateway(
            script = DeviceScript(
                observations = listOf(
                    page("第一页"),
                    page("第二页"),
                    page("第三页"),
                    page("第四页"),
                ),
                actionResults = listOf(ActionResult(success = false, error = "点击失败")),
            ),
        )
        val llm = FakeLlm().apply {
            enqueue(
                toolResponse("tap", """{"nodeId":"0.0"}"""),
                toolResponse("tap", """{"nodeId":"0.0"}"""),
                toolResponse("tap", """{"nodeId":"0.0"}"""),
            )
        }
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            config = agentConfig(),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = ws.receiveAgent()

        val error = assertIs<ServerMessage.Error>(messages.last())
        assertEquals("REPEATED_FAILURE", error.code)
        ws.close()
    }

    @Test
    fun `多轮指令可以引用上一轮片名并播放第三集和暂停`() = testApplication {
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
            config = agentConfig(),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        assertIs<ServerMessage.TaskDone>(ws.receiveAgent().last())

        ws.sendClientMessage(ClientMessage.Text("播放第三集"))
        assertIs<ServerMessage.TaskDone>(ws.receiveAgent().last())

        ws.sendClientMessage(ClientMessage.Text("暂停"))
        assertIs<ServerMessage.TaskDone>(ws.receiveAgent().last())

        assertEquals(3, runner.requests.last().episode)
        val secondTurnRequest = llm.requests.first { request ->
            request.messages.any { it.content?.contains("播放第三集") == true }
        }
        assertTrue(secondTurnRequest.messages.any { it.content?.contains("庆余年") == true })
        assertTrue(secondTurnRequest.messages.any { it.content?.contains("第 1 集") == true })
        assertTrue(
            device.actions.any {
                it is DeviceAction.PressKey && it.key == com.ohmytv.core.device.Key.MEDIA_PLAY_PAUSE
            },
        )
        ws.close()
    }

    @Test
    fun `Agent 运行期间手动设备指令被拒绝`() = testApplication {
        val controller = startAgent(
            deviceGateway = FakeDeviceGateway(observation = page("首页")),
            llmClient = SlowLlm(),
            config = agentConfig(),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        assertIs<ServerMessage.State>(ws.receiveMessage())
        assertIs<ServerMessage.State>(ws.receiveMessage())
        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.TAP, nodeId = "0.0"))

        val result = assertIs<ServerMessage.ActionResult>(ws.receiveMessage())
        assertFalse(result.success)

        ws.sendClientMessage(ClientMessage.Cancel)
        withTimeout(5_000) {
            while (true) {
                val message = ws.receiveMessage()
                if (message is ServerMessage.State && message.state == "cancelled") {
                    break
                }
            }
        }
        ws.close()
    }

    @Test
    fun `未配置 LLM 时保留回显并返回明确错误`() = testApplication {
        val controller = startAgent()
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))

        assertIs<ServerMessage.State>(ws.receiveMessage())
        val error = assertIs<ServerMessage.Error>(ws.receiveMessage())
        assertEquals("LLM_NOT_CONFIGURED", error.code)
        ws.close()
    }

    @Test
    fun `网页包含 Agent 步骤取消按钮和确认弹层`() = testApplication {
        startAgent()

        val page = pairingClient().get("/")

        assertEquals(HttpStatusCode.OK, page.status)
        val body = webBundle()
        assertTrue(body.contains("id=\"agent-steps\""))
        assertTrue(body.contains("id=\"btn-agent-cancel\""))
        assertTrue(body.contains("id=\"confirm-layer\""))
        assertTrue(body.contains("id=\"btn-confirm-approve\""))
        assertTrue(body.contains("agent_step"))
        assertTrue(body.contains("type: 'confirm'"))
        assertTrue(body.contains("type: 'cancel'"))
        assertTrue(body.contains("confirm_result"))
        assertTrue(body.contains("已拒绝"))
        assertTrue(body.contains("已允许"))
        assertTrue(body.contains("超时拒绝"))
    }
}
