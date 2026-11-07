package com.ohmytv.agent.confirmation

import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationRequest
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
