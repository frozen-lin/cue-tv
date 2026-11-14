package com.ohmytv.agent.confirmation

import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationRequest
import com.ohmytv.core.agent.confirmation.ConfirmationStateMachine

/**
 * TV 确认层 UI 抽象。
 *
 * 实现负责展示请求并把用户选择回调给确认门；
 * 测试可用假实现直接驱动 [ConfirmationStateMachine]。
 */
interface TvConfirmationUi {
    fun show(
        request: AgentConfirmationRequest,
        machine: ConfirmationStateMachine,
        onDecision: (AgentConfirmationDecision) -> Unit,
    )

    fun dismiss()
}
