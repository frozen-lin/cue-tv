package com.ohmytv.agent.confirmation

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.KeyEvent
import android.widget.Button
import android.widget.LinearLayout
import com.ohmytv.agent.ui.TvControls
import com.ohmytv.agent.ui.TvDesignTokens
import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationRequest
import com.ohmytv.core.agent.confirmation.ConfirmationFocus
import com.ohmytv.core.agent.confirmation.ConfirmationKey
import com.ohmytv.core.agent.confirmation.ConfirmationStateMachine

/**
 * 电视确认层界面。
 *
 * 默认焦点在“拒绝”；方向键切换焦点，确认键执行当前焦点，
 * 返回键直接拒绝。触屏/鼠标点击按钮同样有效。
 */
internal class ConfirmationPanelView(
    context: Context,
    request: AgentConfirmationRequest,
    private val machine: ConfirmationStateMachine,
    private val onDecision: (AgentConfirmationDecision) -> Unit,
) : LinearLayout(context) {

    private val denyButton: Button
    private val approveButton: Button
    private var reported = false

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        // 半透明遮罩：压住底层界面但保留上下文可见，危险操作确认需要这种层次感。
        setBackgroundColor(Color.argb(235, 0, 0, 0))
        val padH = TvControls.dp(context, TvDesignTokens.overscanHorizontal)
        val padV = TvControls.dp(context, TvDesignTokens.spaceXl)
        setPadding(padH, padV, padH, padV)
        isFocusable = true
        isFocusableInTouchMode = true

        addView(
            TvControls.label(
                context,
                "需要确认",
                TvDesignTokens.titleLargeSp,
                TvDesignTokens.warning,
                bold = true,
                spacingTopDp = 0,
                gravity = Gravity.CENTER,
            ),
        )
        addView(
            TvControls.label(
                context,
                "动作：${request.action}",
                TvDesignTokens.bodySp,
                TvDesignTokens.ink,
                gravity = Gravity.CENTER,
            ),
        )
        addView(
            TvControls.label(
                context,
                request.reason,
                TvDesignTokens.labelSp,
                TvDesignTokens.muted,
                gravity = Gravity.CENTER,
            ),
        )
        val timeoutSeconds = (machine.timeoutMs / 1_000L).coerceAtLeast(1L)
        addView(
            TvControls.label(
                context,
                "使用遥控器方向键选择，按确认键执行；${timeoutSeconds} 秒无操作将自动拒绝。",
                TvDesignTokens.labelSp,
                TvDesignTokens.accent,
                spacingTopDp = TvDesignTokens.spaceXs,
                gravity = Gravity.CENTER,
            ),
        )

        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, TvControls.dp(context, TvDesignTokens.spaceLg), 0, 0)
        }
        denyButton = TvControls.button(
            context,
            "拒绝",
            TvControls.ButtonStyle.Deny,
            TvDesignTokens.titleSp,
        ) {
            finish(machine.deny())
        }
        approveButton = TvControls.button(
            context,
            "允许",
            TvControls.ButtonStyle.Approve,
            TvDesignTokens.titleSp,
        ) {
            finish(machine.approve())
        }
        row.addView(denyButton)
        row.addView(approveButton)
        addView(row)

        updateFocus()
        requestFocus()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) {
            return super.dispatchKeyEvent(event)
        }
        val key = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            -> ConfirmationKey.LEFT

            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            -> ConfirmationKey.ENTER

            KeyEvent.KEYCODE_BACK -> ConfirmationKey.BACK
            else -> null
        } ?: return super.dispatchKeyEvent(event)

        val decision = machine.onKey(key)
        updateFocus()
        if (decision != null) {
            finish(decision)
        }
        return true
    }

    private fun updateFocus() {
        val target = if (machine.focus == ConfirmationFocus.DENY) denyButton else approveButton
        target.requestFocus()
    }

    private fun finish(decision: AgentConfirmationDecision) {
        if (reported) {
            return
        }
        reported = true
        onDecision(decision)
    }
}
