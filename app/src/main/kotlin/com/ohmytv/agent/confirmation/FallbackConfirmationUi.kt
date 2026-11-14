package com.ohmytv.agent.confirmation

import android.content.Context
import android.content.Intent
import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationRequest
import com.ohmytv.core.agent.confirmation.ConfirmationStateMachine

/**
 * 无障碍 overlay 不可用时，用全屏 Activity 展示确认层。
 */
internal class FallbackConfirmationUi(
    private val context: Context,
) : TvConfirmationUi {

    private var currentId: String? = null

    override fun show(
        request: AgentConfirmationRequest,
        machine: ConfirmationStateMachine,
        onDecision: (AgentConfirmationDecision) -> Unit,
    ) {
        currentId = request.id
        ConfirmationActivity.register(request.id, onDecision)
        val intent = Intent(context, ConfirmationActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(ConfirmationActivity.EXTRA_ID, request.id)
            putExtra(ConfirmationActivity.EXTRA_ACTION, request.action)
            putExtra(ConfirmationActivity.EXTRA_REASON, request.reason)
            putExtra(ConfirmationActivity.EXTRA_TIMEOUT, machine.timeoutMs)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            ConfirmationActivity.cancel(request.id)
            onDecision(AgentConfirmationDecision.DENIED)
        }
    }

    override fun dismiss() {
        currentId?.let { ConfirmationActivity.cancel(it) }
        currentId = null
    }
}
