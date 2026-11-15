package com.ohmytv.server

import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.audit.AuditEventType
import com.ohmytv.core.audit.InMemoryAuditLogger
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.LlmRequest
import com.ohmytv.core.llm.LlmResponse
import com.ohmytv.core.pairing.MAX_PAIRED_DEVICES
import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.ServerMessage
import com.ohmytv.testkit.DeviceAction
import com.ohmytv.testkit.FakeDeviceGateway
import com.ohmytv.testkit.FakeLlm
import io.ktor.server.testing.testApplication
import io.ktor.websocket.close
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 任务挂设备不挂连接的外部可见行为。
 *
 * 覆盖手机断线后任务继续、跨设备忙碌提示、跨设备取消与确认隔离、移除设备时先取消任务。
 */
class DeviceTaskScopeTest : AgentCommandTestSupport() {

    @Test
    fun `手机断线后 Agent 任务继续执行且重连补齐完成状态`() = testApplication {
        val llm = GatedLlm(toolResponse("finish", """{"success":true,"summary":"已打开影视仓"}"""))
        val controller = startAgent(
            deviceGateway = FakeDeviceGateway(observation = page("首页")),
            llmClient = llm,
            config = agentConfig(),
        )
        val cookie = pairingClient().pairAndGetCookie(controller, "客厅手机")
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())

        ws.sendClientMessage(ClientMessage.Text("打开影视仓"))
        assertIs<ServerMessage.State>(ws.receiveMessage())
        assertIs<ServerMessage.State>(ws.receiveMessage())
        withTimeout(5_000) { llm.called.await() }
        ws.close()

        // 断线不取消任务：放行模型后任务继续跑完。
        llm.release.complete(Unit)
        withTimeout(5_000) {
            while (controller.taskStatus.value.state != "done") {
                delay(20)
            }
        }

        val reconnected = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), reconnected.receiveMessage())
        val status = assertIs<ServerMessage.TaskStatus>(
            reconnected.receiveMessage(includeTaskStatus = true),
        )
        assertEquals("done", status.state)
        assertEquals("客厅手机", status.ownerDeviceName)
        reconnected.close()
    }

    @Test
    fun `第二台设备下任务得到带占用设备名的 DEVICE_BUSY`() = testApplication {
        val llm = GatedLlm(toolResponse("finish", """{"success":true,"summary":"完成"}"""))
        val controller = startAgent(
            deviceGateway = FakeDeviceGateway(observation = page("首页")),
            llmClient = llm,
            config = agentConfig(),
        )
        val living = pairingClient().pairAndGetCookie(controller, "客厅手机")
        val bedroom = pairingClient().pairAndGetCookie(controller, "卧室手机")
        val first = websocketClient().openSession(living)
        assertEquals(ServerMessage.State(state = "connected"), first.receiveMessage())
        val second = websocketClient().openSession(bedroom)
        assertEquals(ServerMessage.State(state = "connected"), second.receiveMessage())

        first.sendClientMessage(ClientMessage.Text("打开影视仓"))
        assertIs<ServerMessage.State>(first.receiveMessage())
        assertIs<ServerMessage.State>(first.receiveMessage())
        withTimeout(5_000) { llm.called.await() }

        second.sendClientMessage(ClientMessage.Text("打开影视仓"))
        assertIs<ServerMessage.State>(second.receiveMessage())
        val agentBusy = assertIs<ServerMessage.Error>(second.receiveMessage())
        assertEquals("DEVICE_BUSY", agentBusy.code)
        assertTrue(agentBusy.message.contains("客厅手机"), agentBusy.message)

        second.sendClientMessage(ClientMessage.Play(keyword = "庆余年", episode = 1, fullscreen = false))
        val playBusy = assertIs<ServerMessage.Error>(second.receiveMessage())
        assertEquals("DEVICE_BUSY", playBusy.code)
        assertTrue(playBusy.message.contains("客厅手机"), playBusy.message)

        llm.release.complete(Unit)
        first.close()
        second.close()
    }

    @Test
    fun `发起设备断线后另一台设备可以取消任务并记录取消者`() = testApplication {
        val llm = GatedLlm(toolResponse("finish", """{"success":true,"summary":"完成"}"""))
        val audit = InMemoryAuditLogger()
        val controller = startAgent(
            deviceGateway = FakeDeviceGateway(observation = page("首页")),
            llmClient = llm,
            config = agentConfig(),
            auditLogger = audit,
        )
        val living = pairingClient().pairAndGetCookie(controller, "客厅手机")
        val bedroom = pairingClient().pairAndGetCookie(controller, "卧室手机")
        val first = websocketClient().openSession(living)
        assertEquals(ServerMessage.State(state = "connected"), first.receiveMessage())
        val second = websocketClient().openSession(bedroom)
        assertEquals(ServerMessage.State(state = "connected"), second.receiveMessage())

        first.sendClientMessage(ClientMessage.Text("打开影视仓"))
        assertIs<ServerMessage.State>(first.receiveMessage())
        assertIs<ServerMessage.State>(first.receiveMessage())
        withTimeout(5_000) { llm.called.await() }
        first.close()

        second.sendClientMessage(ClientMessage.Cancel)
        val cancelled = assertIs<ServerMessage.State>(second.receiveMessage())
        assertEquals("cancelled", cancelled.state)
        withTimeout(5_000) {
            while (controller.taskStatus.value.state != "cancelled") {
                delay(20)
            }
        }

        val recorded = audit.events().filter { it.type == AuditEventType.TASK_CANCELLED }
        assertEquals(1, recorded.size)
        assertTrue(recorded.single().detail!!.contains("卧室手机"), recorded.single().detail!!)
        second.close()
    }

    @Test
    fun `危险动作确认只发给发起设备，其他设备确认被拒`() = testApplication {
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
            // 电视本地确认是必需条件：没有它，危险动作直接判拒绝，手机端收不到确认请求。
            localConfirmationGate = ImmediateDecisionGate(AgentConfirmationDecision.APPROVED),
        )
        val living = pairingClient().pairAndGetCookie(controller, "客厅手机")
        val bedroom = pairingClient().pairAndGetCookie(controller, "卧室手机")
        val first = websocketClient().openSession(living)
        assertEquals(ServerMessage.State(state = "connected"), first.receiveMessage())
        val second = websocketClient().openSession(bedroom)
        assertEquals(ServerMessage.State(state = "connected"), second.receiveMessage())

        first.sendClientMessage(ClientMessage.Text("打开影视仓"))
        var request: ServerMessage.ConfirmRequest? = null
        withTimeout(10_000) {
            while (request == null) {
                val message = first.receiveMessage()
                if (message is ServerMessage.ConfirmRequest) {
                    request = message
                }
            }
        }
        val pending = checkNotNull(request)

        // 另一台设备既收不到确认请求，也不能替发起者批准。
        second.sendClientMessage(ClientMessage.Confirm(pending.id, approved = true))
        val rejected = assertIs<ServerMessage.Error>(second.receiveMessage())
        assertEquals("NO_PENDING_CONFIRMATION", rejected.code)

        // 发起设备仍然可以拒绝这次确认，任务按拒绝继续。
        first.sendClientMessage(ClientMessage.Confirm(pending.id, approved = false))
        val messages = first.receiveAgent()
        assertIs<ServerMessage.TaskDone>(messages.last())
        assertTrue(device.actions.none { it is DeviceAction.Tap })
        first.close()
        second.close()
    }

    @Test
    fun `移除正在跑任务的设备会先取消任务并写审计`() = testApplication {
        val llm = GatedLlm(toolResponse("finish", """{"success":true,"summary":"完成"}"""))
        val audit = InMemoryAuditLogger()
        val controller = startAgent(
            deviceGateway = FakeDeviceGateway(observation = page("首页")),
            llmClient = llm,
            config = agentConfig(),
            auditLogger = audit,
        )
        val cookie = pairingClient().pairAndGetCookie(controller, "客厅手机")
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())

        ws.sendClientMessage(ClientMessage.Text("打开影视仓"))
        assertIs<ServerMessage.State>(ws.receiveMessage())
        assertIs<ServerMessage.State>(ws.receiveMessage())
        withTimeout(5_000) { llm.called.await() }

        val target = controller.pairedDevices.value.first { it.name == "客厅手机" }
        assertTrue(controller.revokeDevice(target.id))

        withTimeout(5_000) {
            while (controller.taskStatus.value.state != "cancelled") {
                delay(20)
            }
        }
        assertNull(controller.activeDeviceTaskOwner())
        val removed = audit.events().filter { it.type == AuditEventType.DEVICE_REMOVED }
        assertEquals(1, removed.size)
        val detail = removed.single().detail!!
        assertTrue(detail.contains("客厅手机"), detail)
        assertTrue(detail.contains("取消"), detail)
    }

    @Test
    fun `同一设备重连后待确认请求随发起连接失效`() = testApplication {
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
            // 确认超时远大于测试上限：走超时分支会直接超时失败。
            config = agentConfig(confirmationTimeout = 30_000L),
            localConfirmationGate = ImmediateDecisionGate(AgentConfirmationDecision.APPROVED),
            auditLogger = audit,
        )
        val cookie = pairingClient().pairAndGetCookie(controller, "客厅手机")
        val first = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), first.receiveMessage())

        first.sendClientMessage(ClientMessage.Text("打开影视仓"))
        var request: ServerMessage.ConfirmRequest? = null
        withTimeout(10_000) {
            while (request == null) {
                val message = first.receiveMessage()
                if (message is ServerMessage.ConfirmRequest) {
                    request = message
                }
            }
        }
        val pending = checkNotNull(request)

        // 同一设备重连顶替旧连接：待确认请求没有别的连接能批，必须立即作废。
        val second = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), second.receiveMessage())
        val requestsOnSecond = mutableListOf<String>()
        val messages = second.receiveAgent { requestsOnSecond += it.id }
        assertIs<ServerMessage.TaskDone>(messages.last())
        assertTrue(requestsOnSecond.isEmpty(), "重连后的连接不应收到确认请求：$requestsOnSecond")
        assertTrue(device.actions.none { it is DeviceAction.Tap }, "确认作废后危险动作不应执行")
        assertTrue(
            audit.events().any {
                it.type == AuditEventType.CONFIRM_RESULT && it.resultSummary == "发起设备已断开"
            },
            "确认作废要写审计：${audit.events().map { it.detail }}",
        )

        // 重连后的连接也批不了旧请求。
        second.sendClientMessage(ClientMessage.Confirm(pending.id, approved = true))
        val rejected = assertIs<ServerMessage.Error>(second.receiveMessage())
        assertEquals("NO_PENDING_CONFIRMATION", rejected.code)
        second.close()
    }

    @Test
    fun `第 11 台配对自动淘汰正在跑任务的设备并写审计`() = testApplication {
        val llm = GatedLlm(toolResponse("finish", """{"success":true,"summary":"完成"}"""))
        val audit = InMemoryAuditLogger()
        val controller = startAgent(
            deviceGateway = FakeDeviceGateway(observation = page("首页")),
            llmClient = llm,
            config = agentConfig(),
            auditLogger = audit,
        )
        val cookie = pairingClient().pairAndGetCookie(controller, "客厅手机")
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())
        ws.sendClientMessage(ClientMessage.Text("打开影视仓"))
        assertIs<ServerMessage.State>(ws.receiveMessage())
        assertIs<ServerMessage.State>(ws.receiveMessage())
        withTimeout(5_000) { llm.called.await() }

        // 再配对 9 台凑满 10 台：最久未连接的正是正在跑任务的「客厅手机」。
        // 这里直接走控制器：配对接口按 IP 限流，11 次 HTTP 配对会先撞上 429。
        repeat(MAX_PAIRED_DEVICES - 1) { index ->
            controller.redeemPairing(
                controller.issuePairingToken().token,
                "10.0.0.${index + 3}",
                "手机${index + 2}",
            )
        }
        assertEquals("客厅手机", controller.pairedDevices.value.minByOrNull { it.lastConnectedSeq }?.name)

        assertIs<PairingOutcome.Success>(
            controller.redeemPairing(controller.issuePairingToken().token, "10.0.0.99", "新手机"),
        )

        withTimeout(5_000) {
            while (controller.taskStatus.value.state != "cancelled") {
                delay(20)
            }
        }
        assertNull(controller.activeDeviceTaskOwner())
        assertTrue(controller.pairedDevices.value.none { it.name == "客厅手机" })
        val reason = withTimeout(5_000) { ws.closeReason.await() }
        assertEquals(4401.toShort(), reason?.code)
        val removed = audit.events().filter { it.type == AuditEventType.DEVICE_REMOVED }
        assertEquals(1, removed.size)
        val detail = removed.single().detail!!
        assertTrue(detail.contains("客厅手机"), detail)
        assertTrue(detail.contains("取消"), detail)
    }

    @Test
    fun `取消任务推送的文案与状态中心一致`() = testApplication {
        val llm = GatedLlm(toolResponse("finish", """{"success":true,"summary":"完成"}"""))
        val controller = startAgent(
            deviceGateway = FakeDeviceGateway(observation = page("首页")),
            llmClient = llm,
            config = agentConfig(),
        )
        val cookie = pairingClient().pairAndGetCookie(controller, "客厅手机")
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())
        ws.sendClientMessage(ClientMessage.Text("打开影视仓"))
        assertIs<ServerMessage.State>(ws.receiveMessage())
        assertIs<ServerMessage.State>(ws.receiveMessage())
        withTimeout(5_000) { llm.called.await() }

        ws.sendClientMessage(ClientMessage.Cancel)

        var pushed: ServerMessage.State? = null
        withTimeout(5_000) {
            while (pushed == null) {
                val message = ws.receiveMessage()
                if (message is ServerMessage.State &&
                    message.state == "cancelled" &&
                    message.detail == "任务已取消"
                ) {
                    pushed = message
                }
            }
        }
        assertEquals(controller.taskStatus.value.detail, checkNotNull(pushed).detail)
        ws.close()
    }

    /** 停在第一次模型调用上的假模型：任务保持「正在执行」，直到测试放行或取消。 */
    private class GatedLlm(private val response: LlmResponse) : LlmClient {
        val called = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()

        override suspend fun complete(request: LlmRequest): LlmResponse {
            called.complete(Unit)
            release.await()
            return response
        }
    }
}
