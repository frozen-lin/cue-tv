package com.ohmytv.agent.confirmation

import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationRequest
import com.ohmytv.core.agent.confirmation.ConfirmationFocus
import com.ohmytv.core.agent.confirmation.ConfirmationStateMachine
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TvConfirmationGateTest {

    private val request = AgentConfirmationRequest(
        id = "c1",
        action = "tap「立即购买」",
        reason = "准备执行「立即购买」（支付或会员），需要确认",
    )

    @Test
    fun `用户允许时返回允许`() = runBlocking {
        val ui = FakeConfirmationUi { machine ->
            machine.approve()
        }
        val gate = TvConfirmationGate(ui, timeoutMs = 1_000L)

        val decision = gate.requestDecision(request)

        assertEquals(AgentConfirmationDecision.APPROVED, decision)
        assertTrue(ui.dismissed)
    }

    @Test
    fun `用户拒绝时返回拒绝`() = runBlocking {
        val ui = FakeConfirmationUi { machine ->
            machine.deny()
        }
        val gate = TvConfirmationGate(ui, timeoutMs = 1_000L)

        val decision = gate.requestDecision(request)

        assertEquals(AgentConfirmationDecision.DENIED, decision)
        assertTrue(ui.dismissed)
    }

    @Test
    fun `无响应时超时拒绝`() = runBlocking {
        val ui = FakeConfirmationUi { }
        val gate = TvConfirmationGate(ui, timeoutMs = 50L)

        val decision = gate.requestDecision(request)

        assertEquals(AgentConfirmationDecision.TIMEOUT, decision)
        assertTrue(ui.dismissed)
    }

    @Test
    fun `确认层展示请求且默认焦点在拒绝`() = runBlocking {
        val ui = FakeConfirmationUi { }
        val gate = TvConfirmationGate(ui, timeoutMs = 50L)

        gate.requestDecision(request)

        assertEquals(request, ui.request)
        assertEquals(ConfirmationFocus.DENY, ui.machine?.focus)
    }

    @Test
    fun `requestConfirmation 只在允许时返回真`() = runBlocking {
        val approved = TvConfirmationGate(
            FakeConfirmationUi { it.approve() },
            timeoutMs = 1_000L,
        )
        val denied = TvConfirmationGate(
            FakeConfirmationUi { it.deny() },
            timeoutMs = 1_000L,
        )

        assertTrue(approved.requestConfirmation(request))
        assertFalse(denied.requestConfirmation(request))
    }

    @Test
    fun `确认层展示异常时默认拒绝并尝试关闭`() = runBlocking {
        var dismissed = false
        val ui = object : TvConfirmationUi {
            override fun show(
                request: AgentConfirmationRequest,
                machine: ConfirmationStateMachine,
                onDecision: (AgentConfirmationDecision) -> Unit,
            ) {
                throw IllegalStateException("无法展示确认层")
            }

            override fun dismiss() {
                dismissed = true
            }
        }

        val decision = TvConfirmationGate(ui, timeoutMs = 1_000L).requestDecision(request)

        assertEquals(AgentConfirmationDecision.DENIED, decision)
        assertTrue(dismissed)
    }

    @Test
    fun `关闭确认层异常不影响已产生的决定`() = runBlocking {
        val ui = object : TvConfirmationUi {
            override fun show(
                request: AgentConfirmationRequest,
                machine: ConfirmationStateMachine,
                onDecision: (AgentConfirmationDecision) -> Unit,
            ) {
                onDecision(machine.approve())
            }

            override fun dismiss() {
                throw IllegalStateException("关闭失败")
            }
        }

        val decision = TvConfirmationGate(ui, timeoutMs = 1_000L).requestDecision(request)

        assertEquals(AgentConfirmationDecision.APPROVED, decision)
    }

    private class FakeConfirmationUi(
        private val onShown: (ConfirmationStateMachine) -> Unit,
    ) : TvConfirmationUi {
        var request: AgentConfirmationRequest? = null
        var machine: ConfirmationStateMachine? = null
        var dismissed = false

        override fun show(
            request: AgentConfirmationRequest,
            machine: ConfirmationStateMachine,
            onDecision: (AgentConfirmationDecision) -> Unit,
        ) {
            this.request = request
            this.machine = machine
            onShown(machine)
            machine.decision?.let(onDecision)
        }

        override fun dismiss() {
            dismissed = true
        }
    }
}
