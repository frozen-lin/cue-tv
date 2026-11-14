package com.ohmytv.agent.confirmation

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.ohmytv.agent.accessibility.TvAccessibilityService
import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationRequest
import com.ohmytv.core.agent.confirmation.ConfirmationStateMachine

/**
 * 使用无障碍 `TYPE_ACCESSIBILITY_OVERLAY` 展示确认层。
 *
 * 该窗口由无障碍服务创建，不需要悬浮窗权限；窗口可获得焦点，
 * 因此遥控器方向键和确认键可以直接操作按钮。
 */
internal class AccessibilityOverlayConfirmationUi(
    private val serviceProvider: () -> TvAccessibilityService? = { TvAccessibilityService.current() },
) : TvConfirmationUi {

    private val handler = Handler(Looper.getMainLooper())
    private var active: Overlay? = null

    override fun show(
        request: AgentConfirmationRequest,
        machine: ConfirmationStateMachine,
        onDecision: (AgentConfirmationDecision) -> Unit,
    ) {
        handler.post {
            val service = serviceProvider()
            if (service == null) {
                onDecision(AgentConfirmationDecision.DENIED)
                return@post
            }
            dismissOnMain()
            val view = ConfirmationPanelView(service, request, machine, onDecision)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
            }
            val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            try {
                windowManager.addView(view, params)
                view.requestFocus()
                active = Overlay(windowManager, view)
            } catch (_: Exception) {
                onDecision(AgentConfirmationDecision.DENIED)
            }
        }
    }

    override fun dismiss() {
        handler.post { dismissOnMain() }
    }

    private fun dismissOnMain() {
        active?.let { overlay ->
            runCatching { overlay.windowManager.removeView(overlay.view) }
        }
        active = null
    }

    private data class Overlay(
        val windowManager: WindowManager,
        val view: View,
    )
}
