package com.ohmytv.core.agent

import com.ohmytv.core.audit.AuditEvent
import com.ohmytv.core.audit.AuditEventType
import com.ohmytv.core.device.SensitiveTextRedactor
import kotlinx.coroutines.CancellationException
import java.util.UUID

/**
 * 危险动作分类与确认门。
 *
 * 命中危险动作时先经确认门；未获确认则记录拒绝并返回 true，
 * 主循环跳过执行进入下一轮。同一签名被拒绝后不再询问。
 */
internal class DangerGate(
    private val context: AgentExecutionContext,
    private val tools: AgentTools,
    private val confirmationGate: AgentConfirmationGate,
    /** 激活插件声明的危险语义；分类器据此扩展词表。 */
    private val dangerousSemantics: List<DangerousActionSemantics> = emptyList(),
) {

    /** 危险动作未获确认时返回 true。 */
    suspend fun confirmIfDangerous(call: AgentToolCall): Boolean {
        val danger = DangerousActionClassifier.classify(
            call,
            context.observation,
            dangerousSemantics,
        ) ?: return false
        // 包含危险动作的轨迹永不写入缓存，即使本次获得确认。
        context.dangerousEncountered = true
        context.cacheable = false

        val decision = confirm(danger)
        if (decision == AgentConfirmationDecision.APPROVED) {
            return false
        }

        val denial = if (decision == AgentConfirmationDecision.TIMEOUT) {
            "危险操作确认超时，已拒绝：${danger.reason}"
        } else {
            "危险操作未获确认：${danger.reason}"
        }
        context.state = context.memory.recordStep(
            state = context.state,
            record = AgentActionRecord(
                step = context.state.step + 1,
                toolName = call.name,
                argumentsSummary = tools.argumentsSummary(call),
                resultSummary = denial,
                success = false,
            ),
            outcome = AgentOutcome.C,
            errorDescription = denial,
            summary = denial,
            notes = context.state.importantNotes,
            noChange = false,
            deniedActionSignatures = context.state.deniedActionSignatures + danger.signature,
        )
        context.auditLogger.log(
            AuditEvent(
                timestampMs = context.clock.nowMillis(),
                path = context.currentAuditPath(),
                type = AuditEventType.ACTION,
                step = context.state.step,
                tool = call.name,
                argumentsSummary = tools.argumentsSummary(call),
                resultSummary = denial,
                success = false,
                detail = decision.name,
            ),
        )
        context.emit(
            AgentProgress(
                step = context.state.step,
                thought = call.thought,
                toolName = call.name,
                summary = context.redact(denial),
                outcome = AgentOutcome.C,
                mediaState = context.mediaState,
            ),
        )
        return true
    }

    /** 危险动作确认；同一签名被拒绝后不再询问。 */
    private suspend fun confirm(danger: DangerousAction): AgentConfirmationDecision {
        if (danger.signature in context.state.deniedActionSignatures) {
            return AgentConfirmationDecision.DENIED
        }
        val request = AgentConfirmationRequest(
            id = UUID.randomUUID().toString(),
            action = SensitiveTextRedactor.redact(danger.action) ?: danger.action,
            reason = SensitiveTextRedactor.redact(danger.reason) ?: danger.reason,
        )
        context.auditLogger.log(
            AuditEvent(
                timestampMs = context.clock.nowMillis(),
                path = context.currentAuditPath(),
                type = AuditEventType.CONFIRM_REQUEST,
                tool = danger.category.name,
                resultSummary = request.reason,
                confirmationId = request.id,
            ),
        )
        val decision = try {
            confirmationGate.requestDecision(request)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            AgentConfirmationDecision.DENIED
        }
        context.auditLogger.log(
            AuditEvent(
                timestampMs = context.clock.nowMillis(),
                path = context.currentAuditPath(),
                type = AuditEventType.CONFIRM_RESULT,
                tool = danger.category.name,
                resultSummary = request.action,
                success = decision == AgentConfirmationDecision.APPROVED,
                confirmationId = request.id,
                detail = decision.name,
            ),
        )
        return decision
    }
}
