package com.ohmytv.agent.confirmation

import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationGate
import com.ohmytv.core.agent.AgentConfirmationRequest
import com.ohmytv.core.agent.confirmation.ConfirmationStateMachine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * TV 端确认门。
 *
 * 展示确认层后等待用户用遥控器操作；超过 [timeoutMs] 无响应按超时拒绝处理。
 * 无论成功、拒绝、超时还是取消，都会关闭确认层。
 */
class TvConfirmationGate(
    private val ui: TvConfirmationUi,
    private val timeoutMs: Long = ConfirmationStateMachine.DEFAULT_TIMEOUT_MS,
) : AgentConfirmationGate {

    override suspend fun requestConfirmation(request: AgentConfirmationRequest): Boolean =
        requestDecision(request) == AgentConfirmationDecision.APPROVED

    override suspend fun requestDecision(
        request: AgentConfirmationRequest,
    ): AgentConfirmationDecision {
        val machine = ConfirmationStateMachine(request, timeoutMs)
        val result = CompletableDeferred<AgentConfirmationDecision>()
        try {
            ui.show(request, machine) { decision -> result.complete(decision) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            try {
                ui.dismiss()
            } catch (_: Exception) {
                // 忽略关闭失败。
            }
            return AgentConfirmationDecision.DENIED
        }
        return try {
            withTimeoutOrNull(timeoutMs) { result.await() } ?: machine.onTimeout()
        } finally {
            try {
                ui.dismiss()
            } catch (_: Exception) {
                // 关闭确认层失败不应影响任务结果。
            }
        }
    }
}
