package com.ohmytv.core.agent

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConfirmationGateTest {

    private val request = AgentConfirmationRequest(
        id = "c1",
        action = "tap「立即购买」",
        reason = "准备执行「立即购买」（支付或会员），需要确认",
    )

    @Test
    fun `电视允许且手机允许时允许`() = runTest {
        val gate = CompositeConfirmationGate(
            remote = ImmediateGate(AgentConfirmationDecision.APPROVED),
            local = ImmediateGate(AgentConfirmationDecision.APPROVED),
        )

        assertEquals(AgentConfirmationDecision.APPROVED, gate.requestDecision(request))
    }

    @Test
    fun `电视拒绝且手机允许时拒绝`() = runTest {
        val gate = CompositeConfirmationGate(
            remote = ImmediateGate(AgentConfirmationDecision.APPROVED),
            local = ImmediateGate(AgentConfirmationDecision.DENIED),
        )

        assertEquals(AgentConfirmationDecision.DENIED, gate.requestDecision(request))
    }

    @Test
    fun `手机拒绝可以否决电视允许`() = runTest {
        val gate = CompositeConfirmationGate(
            remote = ImmediateGate(AgentConfirmationDecision.DENIED),
            local = ImmediateGate(AgentConfirmationDecision.APPROVED),
        )

        assertEquals(AgentConfirmationDecision.DENIED, gate.requestDecision(request))
    }

    @Test
    fun `电视超时默认拒绝即使手机允许`() = runTest {
        val gate = CompositeConfirmationGate(
            remote = ImmediateGate(AgentConfirmationDecision.APPROVED),
            local = ImmediateGate(AgentConfirmationDecision.TIMEOUT),
        )

        assertEquals(AgentConfirmationDecision.TIMEOUT, gate.requestDecision(request))
    }

    @Test
    fun `手机超时不影响电视允许`() = runTest {
        val gate = CompositeConfirmationGate(
            remote = ImmediateGate(AgentConfirmationDecision.TIMEOUT),
            local = ImmediateGate(AgentConfirmationDecision.APPROVED),
        )

        assertEquals(AgentConfirmationDecision.APPROVED, gate.requestDecision(request))
    }

    @Test
    fun `两端都超时返回超时`() = runTest {
        val gate = CompositeConfirmationGate(
            remote = ImmediateGate(AgentConfirmationDecision.TIMEOUT),
            local = ImmediateGate(AgentConfirmationDecision.TIMEOUT),
        )

        assertEquals(AgentConfirmationDecision.TIMEOUT, gate.requestDecision(request))
    }

    @Test
    fun `没有电视本地确认层时拒绝即使手机允许`() = runTest {
        val gate = CompositeConfirmationGate(
            remote = ImmediateGate(AgentConfirmationDecision.APPROVED),
            local = null,
        )

        assertEquals(AgentConfirmationDecision.DENIED, gate.requestDecision(request))
        assertFalse(gate.requestConfirmation(request))
    }

    @Test
    fun `requestConfirmation 只在电视与手机都允许时返回真`() = runTest {
        val approved = CompositeConfirmationGate(
            remote = ImmediateGate(AgentConfirmationDecision.APPROVED),
            local = ImmediateGate(AgentConfirmationDecision.APPROVED),
        )
        val denied = CompositeConfirmationGate(
            remote = ImmediateGate(AgentConfirmationDecision.APPROVED),
            local = ImmediateGate(AgentConfirmationDecision.DENIED),
        )
        val timeout = CompositeConfirmationGate(
            remote = ImmediateGate(AgentConfirmationDecision.APPROVED),
            local = ImmediateGate(AgentConfirmationDecision.TIMEOUT),
        )

        assertTrue(approved.requestConfirmation(request))
        assertFalse(denied.requestConfirmation(request))
        assertFalse(timeout.requestConfirmation(request))
    }

    private class ImmediateGate(
        private val decision: AgentConfirmationDecision,
    ) : AgentConfirmationGate {
        override suspend fun requestConfirmation(request: AgentConfirmationRequest): Boolean =
            decision == AgentConfirmationDecision.APPROVED

        override suspend fun requestDecision(
            request: AgentConfirmationRequest,
        ): AgentConfirmationDecision = decision
    }
}
