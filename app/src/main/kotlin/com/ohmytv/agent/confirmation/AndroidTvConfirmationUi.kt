package com.ohmytv.agent.confirmation

import android.content.Context
import com.ohmytv.agent.accessibility.TvAccessibilityService
import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationRequest
import com.ohmytv.core.agent.confirmation.ConfirmationStateMachine

/**
 * TV 确认层入口：无障碍服务可用时使用 accessibility overlay，
 * 否则退回全屏 Activity。
 */
internal class AndroidTvConfirmationUi(
    context: Context,
    private val serviceProvider: () -> TvAccessibilityService? = { TvAccessibilityService.current() },
) : TvConfirmationUi {

    private val overlay = AccessibilityOverlayConfirmationUi(serviceProvider)
    private val fallback = FallbackConfirmationUi(context)
    private var active: TvConfirmationUi? = null

    override fun show(
        request: AgentConfirmationRequest,
        machine: ConfirmationStateMachine,
        onDecision: (AgentConfirmationDecision) -> Unit,
    ) {
        val ui = if (serviceProvider() != null) overlay else fallback
        active = ui
        ui.show(request, machine, onDecision)
    }

    override fun dismiss() {
        active?.dismiss()
        active = null
    }
}
