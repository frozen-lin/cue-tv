package com.ohmytv.core.agent

import com.ohmytv.core.audit.AuditEvent
import com.ohmytv.core.audit.AuditEventType

/**
 * 按白名单关闭当前观测中的广告、更新和评分弹窗。
 *
 * 关闭弹窗不属于危险操作，不需要确认；命中并关闭时返回 true，
 * 主循环据此跳过本轮决策直接进入下一轮。
 */
internal class PopupCloseStep(
    private val context: AgentExecutionContext,
    private val popupCloser: PopupCloser,
) {

    /** 命中并关闭白名单弹窗时返回 true。 */
    suspend fun closeIfPending(): Boolean {
        val observation = context.observation ?: return false
        if (context.popupCloseCount >= MAX_POPUP_CLOSES) {
            return false
        }
        val popupResult = popupCloser.closeIfPresent(observation)
        if (!popupResult.closed) {
            return false
        }

        context.popupCloseCount += 1
        val afterPopup = popupResult.observation ?: context.safeObserve() ?: observation
        context.state = context.memory.recordStep(
            state = context.state,
            record = AgentActionRecord(
                step = context.state.step + 1,
                toolName = "popup_close",
                argumentsSummary = popupResult.match?.signature.orEmpty(),
                resultSummary = popupResult.summary,
                success = true,
            ),
            outcome = AgentOutcome.A,
            errorDescription = null,
            summary = popupResult.summary,
            notes = context.state.importantNotes,
            noChange = false,
        )
        context.observation = afterPopup
        context.mediaState = context.safeMediaState()
        context.auditLogger.log(
            AuditEvent(
                timestampMs = context.clock.nowMillis(),
                path = context.currentAuditPath(),
                type = AuditEventType.POPUP_CLOSED,
                step = context.state.step,
                tool = "popup_close",
                resultSummary = popupResult.summary,
                success = true,
                detail = popupResult.match?.kind?.name,
            ),
        )
        context.emit(
            AgentProgress(
                step = context.state.step,
                toolName = "popup_close",
                summary = context.redact(popupResult.summary),
                outcome = AgentOutcome.A,
                mediaState = context.mediaState,
            ),
        )
        return true
    }

    private companion object {
        const val MAX_POPUP_CLOSES: Int = 3
    }
}
