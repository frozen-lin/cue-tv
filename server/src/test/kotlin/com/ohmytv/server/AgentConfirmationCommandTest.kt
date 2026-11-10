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

class AgentConfirmationCommandTest : AgentCommandTestSupport() {
    @Test
    fun `危险动作拒绝后不执行设备动作`() = testApplication {
        val device = FakeDeviceGateway(observation = paymentPage())
        val llm = FakeLlm().apply {
            enqueue(
                toolResponse("observe"),
                toolResponse("tap", """{"nodeId":"0.1"}"""),
                toolResponse("finish", """{"success":true,"summary":"已跳过付费"}"""),
            )
        }
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            config = agentConfig(),
            localConfirmationGate = ImmediateDecisionGate(AgentConfirmationDecision.APPROVED),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = ws.receiveAgent { request ->
            ws.sendClientMessage(ClientMessage.Confirm(request.id, approved = false))
        }

        assertEquals(1, messages.filterIsInstance<ServerMessage.ConfirmRequest>().size)
        assertTrue(device.actions.none { it is DeviceAction.Tap })
        assertIs<ServerMessage.TaskDone>(messages.last())
        ws.close()
    }

    @Test
    fun `危险动作获准后执行`() = testApplication {
        val device = FakeDeviceGateway(observation = paymentPage())
        val llm = FakeLlm().apply {
            enqueue(
                toolResponse("observe"),
                toolResponse("tap", """{"nodeId":"0.1"}"""),
                toolResponse("finish", """{"success":true,"summary":"已完成"}"""),
            )
        }
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            config = agentConfig(),
            localConfirmationGate = ImmediateDecisionGate(AgentConfirmationDecision.APPROVED),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = ws.receiveAgent { request ->
            ws.sendClientMessage(ClientMessage.Confirm(request.id, approved = true))
        }

        assertTrue(messages.any { it is ServerMessage.ConfirmRequest })
        assertTrue(device.actions.any { it is DeviceAction.Tap && it.nodeId == "0.1" })
        assertIs<ServerMessage.TaskDone>(messages.last())
        ws.close()
    }

    @Test
    fun `拒绝后网页收到确认结果`() = testApplication {
        val device = FakeDeviceGateway(observation = paymentPage())
        val llm = FakeLlm().apply {
            enqueue(
                toolResponse("observe"),
                toolResponse("tap", """{"nodeId":"0.1"}"""),
                toolResponse("finish", """{"success":true,"summary":"已跳过付费"}"""),
            )
        }
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            config = agentConfig(),
            localConfirmationGate = ImmediateDecisionGate(AgentConfirmationDecision.APPROVED),
        )
        val ws = openAgentSession(controller)
        var requestId = ""

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = ws.receiveAgent { request ->
            requestId = request.id
            ws.sendClientMessage(ClientMessage.Confirm(request.id, approved = false))
        }

        val result = messages.filterIsInstance<ServerMessage.ConfirmResult>().single()
        assertEquals("denied", result.result)
        assertFalse(result.approved)
        assertEquals(requestId, result.id)
        assertTrue(device.actions.none { it is DeviceAction.Tap })
        ws.close()
    }

    @Test
    fun `允许后网页收到确认结果`() = testApplication {
        val device = FakeDeviceGateway(observation = paymentPage())
        val llm = FakeLlm().apply {
            enqueue(
                toolResponse("observe"),
                toolResponse("tap", """{"nodeId":"0.1"}"""),
                toolResponse("finish", """{"success":true,"summary":"已完成"}"""),
            )
        }
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            config = agentConfig(),
            localConfirmationGate = ImmediateDecisionGate(AgentConfirmationDecision.APPROVED),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = ws.receiveAgent { request ->
            ws.sendClientMessage(ClientMessage.Confirm(request.id, approved = true))
        }

        val result = messages.filterIsInstance<ServerMessage.ConfirmResult>().single()
        assertEquals("approved", result.result)
        assertTrue(result.approved)
        assertTrue(device.actions.any { it is DeviceAction.Tap && it.nodeId == "0.1" })
        ws.close()
    }

    @Test
    fun `确认超时网页收到超时结果`() = testApplication {
        val device = FakeDeviceGateway(observation = paymentPage())
        val llm = FakeLlm().apply {
            enqueue(
                toolResponse("observe"),
                toolResponse("tap", """{"nodeId":"0.1"}"""),
                toolResponse("finish", """{"success":true,"summary":"已跳过付费"}"""),
            )
        }
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            config = agentConfig(confirmationTimeout = 100L),
            localConfirmationGate = ImmediateDecisionGate(AgentConfirmationDecision.TIMEOUT),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = ws.receiveAgent()

        val result = messages.filterIsInstance<ServerMessage.ConfirmResult>().single()
        assertEquals("timeout", result.result)
        assertFalse(result.approved)
        assertTrue(device.actions.none { it is DeviceAction.Tap })
        ws.close()
    }

    @Test
    fun `拒绝后同一危险动作不重复请求确认`() = testApplication {
        val device = FakeDeviceGateway(observation = paymentPage())
        val llm = FakeLlm().apply {
            enqueue(
                toolResponse("observe"),
                toolResponse("tap", """{"nodeId":"0.1"}"""),
                toolResponse("tap", """{"nodeId":"0.1"}"""),
                toolResponse("finish", """{"success":true,"summary":"已跳过付费"}"""),
            )
        }
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            config = agentConfig(),
            localConfirmationGate = ImmediateDecisionGate(AgentConfirmationDecision.APPROVED),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = ws.receiveAgent { request ->
            ws.sendClientMessage(ClientMessage.Confirm(request.id, approved = false))
        }

        assertEquals(1, messages.count { it is ServerMessage.ConfirmRequest })
        assertTrue(device.actions.none { it is DeviceAction.Tap })
        assertIs<ServerMessage.TaskDone>(messages.last())
        ws.close()
    }

    @Test
    fun `本地确认层允许时执行动作并通知网页`() = testApplication {
        val device = FakeDeviceGateway(observation = paymentPage())
        val llm = FakeLlm().apply {
            enqueue(
                toolResponse("observe"),
                toolResponse("tap", """{"nodeId":"0.1"}"""),
                toolResponse("finish", """{"success":true,"summary":"已完成"}"""),
            )
        }
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            config = agentConfig(),
            localConfirmationGate = ImmediateDecisionGate(AgentConfirmationDecision.APPROVED),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = ws.receiveAgent()

        val result = messages.filterIsInstance<ServerMessage.ConfirmResult>().single()
        assertEquals("approved", result.result)
        assertTrue(device.actions.any { it is DeviceAction.Tap && it.nodeId == "0.1" })
        ws.close()
    }

    @Test
    fun `本地确认层拒绝时不执行动作`() = testApplication {
        val device = FakeDeviceGateway(observation = paymentPage())
        val llm = FakeLlm().apply {
            enqueue(
                toolResponse("observe"),
                toolResponse("tap", """{"nodeId":"0.1"}"""),
                toolResponse("finish", """{"success":true,"summary":"已跳过付费"}"""),
            )
        }
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            config = agentConfig(),
            localConfirmationGate = ImmediateDecisionGate(AgentConfirmationDecision.DENIED),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = ws.receiveAgent()

        val result = messages.filterIsInstance<ServerMessage.ConfirmResult>().single()
        assertEquals("denied", result.result)
        assertTrue(device.actions.none { it is DeviceAction.Tap })
        ws.close()
    }

    @Test
    fun `审计日志记录确认和动作结果`() = testApplication {
        val device = FakeDeviceGateway(observation = paymentPage())
        val llm = FakeLlm().apply {
            enqueue(
                toolResponse("observe"),
                toolResponse("tap", """{"nodeId":"0.1"}"""),
                toolResponse("finish", """{"success":true,"summary":"已跳过付费"}"""),
            )
        }
        val audit = InMemoryAuditLogger()
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            config = agentConfig(),
            auditLogger = audit,
            localConfirmationGate = ImmediateDecisionGate(AgentConfirmationDecision.APPROVED),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        ws.receiveAgent { request ->
            ws.sendClientMessage(ClientMessage.Confirm(request.id, approved = false))
        }

        val types = audit.events().map { it.type }
        assertTrue(AuditEventType.TASK_START in types)
        assertTrue(AuditEventType.CONFIRM_REQUEST in types)
        assertTrue(AuditEventType.CONFIRM_RESULT in types)
        assertTrue(AuditEventType.ACTION in types)
        assertTrue(AuditEventType.TASK_END in types)
        ws.close()
    }

    @Test
    fun `广告弹窗自动关闭且不触发确认`() = testApplication {
        val popup = Observation(
            packageName = "com.huawei.himovceie",
            nodes = listOf(
                UiNode(
                    nodeId = "0.0",
                    text = "广告",
                    bounds = Bounds(0, 0, 200, 100),
                ),
                UiNode(
                    nodeId = "0.9",
                    text = "关闭",
                    bounds = Bounds(0, 100, 200, 200),
                    clickable = true,
                ),
            ),
        )
        val normal = Observation(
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
        val device = ScriptedDeviceGateway(
            script = DeviceScript(
                observations = listOf(popup, normal, normal, normal, normal),
            ),
        )
        val llm = FakeLlm().apply {
            enqueue(
                toolResponse("observe"),
                toolResponse("tap", """{"nodeId":"0.1"}"""),
                toolResponse("finish", """{"success":true,"summary":"已完成"}"""),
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

        assertEquals(0, messages.count { it is ServerMessage.ConfirmRequest })
        assertEquals(
            listOf("0.9", "0.1"),
            device.actions.filterIsInstance<DeviceAction.Tap>().map { it.nodeId },
        )
        assertIs<ServerMessage.TaskDone>(messages.last())
        ws.close()
    }

    @Test
    fun `确认超时默认拒绝`() = testApplication {
        val device = FakeDeviceGateway(observation = paymentPage())
        val llm = FakeLlm().apply {
            enqueue(
                toolResponse("observe"),
                toolResponse("tap", """{"nodeId":"0.1"}"""),
                toolResponse("finish", """{"success":true,"summary":"已跳过付费"}"""),
            )
        }
        val controller = startAgent(
            deviceGateway = device,
            llmClient = llm,
            config = agentConfig(confirmationTimeout = 100L),
            localConfirmationGate = ImmediateDecisionGate(AgentConfirmationDecision.TIMEOUT),
        )
        val ws = openAgentSession(controller)

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = ws.receiveAgent()

        assertTrue(messages.any { it is ServerMessage.ConfirmResult })
        assertTrue(device.actions.none { it is DeviceAction.Tap })
        assertIs<ServerMessage.TaskDone>(messages.last())
        ws.close()
    }
}
