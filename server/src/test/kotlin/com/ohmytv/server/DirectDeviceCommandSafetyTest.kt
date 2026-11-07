package com.ohmytv.server

import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationGate
import com.ohmytv.core.agent.AgentConfirmationRequest
import com.ohmytv.core.audit.AuditEventType
import com.ohmytv.core.audit.InMemoryAuditLogger
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.UiNode
import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.DeviceActionNames
import com.ohmytv.protocol.ServerMessage
import com.ohmytv.testkit.DeviceAction
import com.ohmytv.testkit.FakeDeviceGateway
import io.ktor.server.testing.testApplication
import io.ktor.websocket.close
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * 直控设备动作必须与 Agent 走同一套危险分类、确认门和审计。
 */
class DirectDeviceCommandSafetyTest {

    @Test
    fun `直控危险点击在手机拒绝后不执行且返回用户拒绝`() = testApplication {
        val device = FakeDeviceGateway(observation = paymentPage())
        val audit = InMemoryAuditLogger()
        val controller = startAgent(
            deviceGateway = device,
            auditLogger = audit,
            localConfirmationGate = FixedGate(AgentConfirmationDecision.APPROVED),
        )
        val ws = connect(controller)

        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.OBSERVE))
        assertIs<ServerMessage.Observation>(ws.receiveMessage())

        ws.sendClientMessage(
            ClientMessage.Device(action = DeviceActionNames.TAP, nodeId = "0.1"),
        )
        val request = assertIs<ServerMessage.ConfirmRequest>(ws.receiveMessage())
        ws.sendClientMessage(ClientMessage.Confirm(request.id, approved = false))

        val confirmResult = assertIs<ServerMessage.ConfirmResult>(ws.receiveMessage())
        assertEquals("denied", confirmResult.result)
        val action = assertIs<ServerMessage.ActionResult>(ws.receiveMessage())
        assertFalse(action.success)
        assertEquals("用户拒绝", action.error)
        assertTrue(device.actions.none { it is DeviceAction.Tap })

        val types = audit.events().map { it.type }
        assertTrue(AuditEventType.CONFIRM_REQUEST in types)
        assertTrue(AuditEventType.CONFIRM_RESULT in types)
        assertTrue(AuditEventType.ACTION in types)
        ws.close()
    }

    @Test
    fun `电视与手机都允许后直控危险点击执行`() = testApplication {
        val device = FakeDeviceGateway(observation = paymentPage())
        val controller = startAgent(
            deviceGateway = device,
            localConfirmationGate = FixedGate(AgentConfirmationDecision.APPROVED),
        )
        val ws = connect(controller)

        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.OBSERVE))
        assertIs<ServerMessage.Observation>(ws.receiveMessage())
        ws.sendClientMessage(
            ClientMessage.Device(action = DeviceActionNames.TAP, nodeId = "0.1"),
        )
        val request = assertIs<ServerMessage.ConfirmRequest>(ws.receiveMessage())
        ws.sendClientMessage(ClientMessage.Confirm(request.id, approved = true))

        val confirmResult = assertIs<ServerMessage.ConfirmResult>(ws.receiveMessage())
        assertEquals("approved", confirmResult.result)
        val action = assertIs<ServerMessage.ActionResult>(ws.receiveMessage())
        assertTrue(action.success)
        assertEquals(listOf(DeviceAction.Tap(nodeId = "0.1", x = null, y = null)), device.actions.filterIsInstance<DeviceAction.Tap>())
        ws.close()
    }

    @Test
    fun `电视拒绝时手机允许也不能执行直控危险动作`() = testApplication {
        val device = FakeDeviceGateway(observation = paymentPage())
        val controller = startAgent(
            deviceGateway = device,
            localConfirmationGate = FixedGate(AgentConfirmationDecision.DENIED),
        )
        val ws = connect(controller)

        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.OBSERVE))
        assertIs<ServerMessage.Observation>(ws.receiveMessage())
        ws.sendClientMessage(
            ClientMessage.Device(action = DeviceActionNames.TAP, nodeId = "0.1"),
        )

        // 电视拒绝会立即结束等待；即使手机随后允许，也不得执行动作。
        var action: ServerMessage.ActionResult? = null
        while (action == null) {
            when (val message = ws.receiveMessage()) {
                is ServerMessage.ConfirmRequest ->
                    ws.sendClientMessage(ClientMessage.Confirm(message.id, approved = true))

                is ServerMessage.ActionResult -> action = message
                else -> Unit
            }
        }
        assertFalse(action.success)
        assertEquals("用户拒绝", action.error)
        assertTrue(device.actions.none { it is DeviceAction.Tap })
        ws.close()
    }

    @Test
    fun `普通直控动作不触发确认但仍写审计`() = testApplication {
        val device = FakeDeviceGateway(observation = normalPage())
        val audit = InMemoryAuditLogger()
        val controller = startAgent(
            deviceGateway = device,
            auditLogger = audit,
            localConfirmationGate = FixedGate(AgentConfirmationDecision.APPROVED),
        )
        val ws = connect(controller)

        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.OBSERVE))
        assertIs<ServerMessage.Observation>(ws.receiveMessage())
        ws.sendClientMessage(
            ClientMessage.Device(action = DeviceActionNames.TAP, nodeId = "0.0"),
        )

        val action = assertIs<ServerMessage.ActionResult>(ws.receiveMessage())
        assertTrue(action.success)
        assertTrue(device.actions.any { it is DeviceAction.Tap && it.nodeId == "0.0" })
        assertTrue(audit.events().any { it.type == AuditEventType.ACTION && it.tool == "tap" })
        ws.close()
    }

    private suspend fun io.ktor.server.testing.ApplicationTestBuilder.connect(
        controller: TvAgentController,
    ): io.ktor.client.plugins.websocket.DefaultClientWebSocketSession {
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())
        return ws
    }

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

    private fun normalPage(): Observation = Observation(
        packageName = "com.huawei.himovceie",
        nodes = listOf(
            UiNode(
                nodeId = "0.0",
                text = "播放",
                bounds = Bounds(0, 0, 200, 100),
                clickable = true,
            ),
        ),
    )

    private class FixedGate(
        private val decision: AgentConfirmationDecision,
    ) : AgentConfirmationGate {
        override suspend fun requestConfirmation(request: AgentConfirmationRequest): Boolean =
            decision == AgentConfirmationDecision.APPROVED

        override suspend fun requestDecision(
            request: AgentConfirmationRequest,
        ): AgentConfirmationDecision = decision
    }
}
