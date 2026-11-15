package com.ohmytv.agent.confirmation

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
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
        setBackgroundColor(Color.argb(235, 0, 0, 0))
        setPadding(dp(64), dp(40), dp(64), dp(40))
        isFocusable = true
        isFocusableInTouchMode = true

        addView(titleView("需要确认"))
        addView(bodyView("动作：${request.action}", 24f, Color.WHITE))
        addView(bodyView(request.reason, 20f, COLOR_MUTED))
        val timeoutSeconds = (machine.timeoutMs / 1_000L).coerceAtLeast(1L)
        addView(
            bodyView(
                "使用遥控器方向键选择，按确认键执行；${timeoutSeconds} 秒无操作将自动拒绝。",
                18f,
                COLOR_INFO,
            ),
        )

        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(28), 0, 0)
        }
        denyButton = makeButton("拒绝", COLOR_DENY)
        approveButton = makeButton("允许", COLOR_APPROVE)
        denyButton.setOnClickListener { finish(machine.deny()) }
        approveButton.setOnClickListener { finish(machine.approve()) }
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

    private fun titleView(text: String): TextView = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 34f)
        setTextColor(COLOR_WARN)
        gravity = Gravity.CENTER
    }

    private fun bodyView(text: String, sizeSp: Float, color: Int): TextView =
        TextView(context).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

    private fun makeButton(text: String, color: Int): Button = Button(context).apply {
        this.text = text
        isAllCaps = false
        isFocusable = true
        isFocusableInTouchMode = true
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            setColor(color)
        }
        setPadding(dp(36), dp(12), dp(36), dp(12))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            marginStart = dp(12)
            marginEnd = dp(12)
        }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics,
    ).toInt()

    private companion object {
        // 配色与手机网页（web/src/style.css）保持一致；拒绝/允许两个按钮保留深色底配白字，
        // 是 10 尺 UI 焦点可见性的需要，不并入浅色状态色。
        val COLOR_MUTED: Int = Color.parseColor("#B4B4B4")
        val COLOR_INFO: Int = Color.parseColor("#4CB3F0")
        val COLOR_WARN: Int = Color.parseColor("#E5A93B")
        val COLOR_DENY: Int = Color.parseColor("#8B3A3A")
        val COLOR_APPROVE: Int = Color.parseColor("#2E7D32")
    }
}
