package com.ohmytv.core.agent.confirmation

import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConfirmationStateMachineTest {

    private val request = AgentConfirmationRequest(
        id = "c1",
        action = "tap「立即购买」",
        reason = "准备执行「立即购买」（支付或会员），需要确认",
    )

    @Test
    fun `默认焦点在拒绝`() {
        val machine = ConfirmationStateMachine(request)

        assertEquals(ConfirmationFocus.DENY, machine.focus)
        assertFalse(machine.isFinished)
    }

    @Test
    fun `默认焦点按确认键执行拒绝`() {
        val machine = ConfirmationStateMachine(request)

        val decision = machine.onKey(ConfirmationKey.ENTER)

        assertEquals(AgentConfirmationDecision.DENIED, decision)
        assertTrue(machine.isFinished)
    }

    @Test
    fun `方向键切换焦点后确认键执行允许`() {
        val machine = ConfirmationStateMachine(request)

        assertEquals(null, machine.onKey(ConfirmationKey.RIGHT))
        assertEquals(ConfirmationFocus.APPROVE, machine.focus)
        assertEquals(AgentConfirmationDecision.APPROVED, machine.onKey(ConfirmationKey.ENTER))
    }

    @Test
    fun `返回键始终拒绝`() {
        val machine = ConfirmationStateMachine(request)
        machine.onKey(ConfirmationKey.LEFT)

        assertEquals(AgentConfirmationDecision.DENIED, machine.onKey(ConfirmationKey.BACK))
    }

    @Test
    fun `超时默认拒绝`() {
        val machine = ConfirmationStateMachine(request)

        assertEquals(AgentConfirmationDecision.TIMEOUT, machine.onTimeout())
    }

    @Test
    fun `已有结果后按键不再改变结果`() {
        val machine = ConfirmationStateMachine(request)
        machine.approve()

        assertEquals(AgentConfirmationDecision.APPROVED, machine.onKey(ConfirmationKey.BACK))
        assertEquals(AgentConfirmationDecision.APPROVED, machine.deny())
        assertEquals(AgentConfirmationDecision.APPROVED, machine.onTimeout())
    }

    @Test
    fun `确认请求原样保留动作和原因`() {
        val machine = ConfirmationStateMachine(request)

        assertEquals("tap「立即购买」", machine.request.action)
        assertTrue(machine.request.reason.contains("支付或会员"))
    }
}
