package com.ohmytv.core.agent

import kotlinx.coroutines.delay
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
    fun `本地允许先返回时立即允许`() = runTest {
        val gate = CompositeConfirmationGate(
            remote = DelayedGate(AgentConfirmationDecision.DENIED, delayMs = 10_000),
            local = ImmediateGate(AgentConfirmationDecision.APPROVED),
        )

        assertEquals(AgentConfirmationDecision.APPROVED, gate.requestDecision(request))
    }

    @Test
    fun `远端拒绝先返回时立即拒绝`() = runTest {
        val gate = CompositeConfirmationGate(
            remote = ImmediateGate(AgentConfirmationDecision.DENIED),
            local = DelayedGate(AgentConfirmationDecision.APPROVED, delayMs = 10_000),
        )

        assertEquals(AgentConfirmationDecision.DENIED, gate.requestDecision(request))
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
    fun `没有本地确认层时使用远端结果`() = runTest {
        val gate = CompositeConfirmationGate(
            remote = ImmediateGate(AgentConfirmationDecision.APPROVED),
            local = null,
        )

        assertEquals(AgentConfirmationDecision.APPROVED, gate.requestDecision(request))
    }

    @Test
    fun `requestConfirmation 只在允许时返回真`() = runTest {
        val approved = CompositeConfirmationGate(
            remote = ImmediateGate(AgentConfirmationDecision.APPROVED),
        )
        val denied = CompositeConfirmationGate(
            remote = ImmediateGate(AgentConfirmationDecision.DENIED),
        )
        val timeout = CompositeConfirmationGate(
            remote = ImmediateGate(AgentConfirmationDecision.TIMEOUT),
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

    private class DelayedGate(
        private val decision: AgentConfirmationDecision,
        private val delayMs: Long,
    ) : AgentConfirmationGate {
        override suspend fun requestConfirmation(request: AgentConfirmationRequest): Boolean {
            delay(delayMs)
            return decision == AgentConfirmationDecision.APPROVED
        }

        override suspend fun requestDecision(
            request: AgentConfirmationRequest,
        ): AgentConfirmationDecision {
            delay(delayMs)
            return decision
        }
    }
}
