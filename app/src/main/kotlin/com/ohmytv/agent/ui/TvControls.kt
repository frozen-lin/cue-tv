package com.ohmytv.agent.ui

import android.animation.ObjectAnimator
import android.animation.StateListAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 原生 TV 控件工厂。
 *
 * 所有可交互控件必须由这里创建：一旦用自定义 background 覆盖系统默认 drawable，
 * 系统焦点高亮就失效了，遥控器导航会"看不到焦点"。此处统一补齐聚焦描边与缩放反馈。
 */
object TvControls {

    /** 聚焦动画时长（毫秒），与 web 端过渡节奏接近。 */
    private const val FOCUS_ANIM_MS: Long = 140

    /** dp 转 px，全项目唯一入口。 */
    fun dp(context: Context, value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        context.resources.displayMetrics,
    ).toInt()

    /** 向白色方向提亮，用于生成聚焦态填充色。 */
    private fun lighten(color: Int, fraction: Float = 0.16f): Int {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        return Color.rgb(
            (r + (255 - r) * fraction).toInt().coerceIn(0, 255),
            (g + (255 - g) * fraction).toInt().coerceIn(0, 255),
            (b + (255 - b) * fraction).toInt().coerceIn(0, 255),
        )
    }

    /** 圆角填充背景；strokeWidthDp 为 0 时不描边。 */
    fun roundedRect(
        context: Context,
        fill: Int,
        radiusDp: Int,
        strokeWidthDp: Int = 0,
        strokeColor: Int = 0,
    ): GradientDrawable {
        val radiusPx = dp(context, radiusDp).toFloat()
        val strokePx = if (strokeWidthDp > 0) dp(context, strokeWidthDp).toFloat() else 0f
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fill)
            if (strokePx > 0f) {
                setStroke(strokePx.toInt(), strokeColor)
            }
        }
    }

    /**
     * 按钮背景状态表。
     *
     * 顺序即优先级：聚焦态必须排在默认态之前；primary 填充本身是 accent，
     * 聚焦描边改用 ink 避免同色不可见。
     */
    private fun statefulBackground(
        context: Context,
        fill: Int,
        radiusDp: Int,
        strokeOnFocus: Int = TvDesignTokens.focusRing,
    ): StateListDrawable {
        val strokeDp = TvDesignTokens.focusStrokeWidthDp
        return StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_focused),
                roundedRect(context, lighten(fill), radiusDp, strokeDp, strokeOnFocus),
            )
            addState(
                intArrayOf(android.R.attr.state_pressed),
                roundedRect(context, TvDesignTokens.active, radiusDp, strokeDp, strokeOnFocus),
            )
            addState(IntArray(0), roundedRect(context, fill, radiusDp))
        }
    }

    /** 聚焦缩放：进入 [TvDesignTokens.FOCUS_SCALE] 倍，离开恢复 1 倍。 */
    private fun attachFocusScale(view: View) {
        val scale = TvDesignTokens.FOCUS_SCALE
        view.stateListAnimator = StateListAnimator().apply {
            addState(
                intArrayOf(android.R.attr.state_focused),
                ObjectAnimator.ofFloat(view, View.SCALE_X, 1f, scale).setDuration(FOCUS_ANIM_MS),
            )
            addState(
                intArrayOf(android.R.attr.state_focused),
                ObjectAnimator.ofFloat(view, View.SCALE_Y, 1f, scale).setDuration(FOCUS_ANIM_MS),
            )
            addState(
                IntArray(0),
                ObjectAnimator.ofFloat(view, View.SCALE_X, scale, 1f).setDuration(FOCUS_ANIM_MS),
            )
            addState(
                IntArray(0),
                ObjectAnimator.ofFloat(view, View.SCALE_Y, scale, 1f).setDuration(FOCUS_ANIM_MS),
            )
        }
    }

    /**
     * 正文/标签文字。spacingTopDp 控制上间距，默认 [TvDesignTokens.spaceSm]；
     * gravity 用于居中标题等场景。
     */
    fun label(
        context: Context,
        text: String,
        sizeSp: Float,
        color: Int,
        bold: Boolean = false,
        spacingTopDp: Int = TvDesignTokens.spaceSm,
        gravity: Int = Gravity.START,
    ): TextView = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        this.gravity = gravity
        if (bold) {
            setTypeface(typeface, Typeface.BOLD)
        }
        setLineSpacing(dp(context, TvDesignTokens.spaceXs).toFloat(), 1.15f)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            topMargin = dp(context, spacingTopDp)
        }
    }

    enum class ButtonStyle {
        /** 中性操作，raised 底白字。 */
        Neutral,

        /** 主操作，accent 底黑字，对齐 web 端主按钮。 */
        Primary,

        /** 拒绝等破坏性语义，深红底白字。 */
        Deny,

        /** 允许等安全语义，深绿底白字。 */
        Approve,
    }

    fun button(
        context: Context,
        text: String,
        style: ButtonStyle = ButtonStyle.Neutral,
        sizeSp: Float = TvDesignTokens.bodySp,
        onClick: (() -> Unit)? = null,
    ): Button {
        val fill = when (style) {
            ButtonStyle.Neutral -> TvDesignTokens.raised
            ButtonStyle.Primary -> TvDesignTokens.accent
            ButtonStyle.Deny -> TvDesignTokens.deny
            ButtonStyle.Approve -> TvDesignTokens.approve
        }
        val textColor =
            if (style == ButtonStyle.Primary) TvDesignTokens.ground else TvDesignTokens.ink
        return Button(context).apply {
            this.text = text
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(textColor)
            isFocusable = true
            isFocusableInTouchMode = true
            background = statefulBackground(
                context = context,
                fill = fill,
                radiusDp = TvDesignTokens.radiusMd,
                strokeOnFocus =
                    if (style == ButtonStyle.Primary) TvDesignTokens.ink
                    else TvDesignTokens.focusRing,
            )
            setPadding(
                dp(context, TvDesignTokens.spaceLg),
                dp(context, TvDesignTokens.spaceMd),
                dp(context, TvDesignTokens.spaceLg),
                dp(context, TvDesignTokens.spaceMd),
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = dp(context, TvDesignTokens.spaceMd)
                topMargin = dp(context, TvDesignTokens.spaceSm)
            }
            attachFocusScale(this)
            onClick?.let { listener -> setOnClickListener { listener() } }
        }
    }

    /** 输入框：常态近黑细描边，聚焦时 accent 描边加粗。 */
    fun input(context: Context, hint: String, inputType: Int): EditText = EditText(context).apply {
        this.hint = hint
        this.inputType = inputType
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TvDesignTokens.bodySp)
        setTextColor(TvDesignTokens.ink)
        setHintTextColor(TvDesignTokens.muted)
        isFocusable = true
        isFocusableInTouchMode = true
        setSingleLine(true)
        background = StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_focused),
                roundedRect(
                    context,
                    TvDesignTokens.ground,
                    TvDesignTokens.radiusSm,
                    TvDesignTokens.focusStrokeWidthDp,
                    TvDesignTokens.accent,
                ),
            )
            addState(
                IntArray(0),
                roundedRect(context, TvDesignTokens.ground, TvDesignTokens.radiusSm, 1, TvDesignTokens.line),
            )
        }
        setPadding(
            dp(context, TvDesignTokens.spaceMd),
            dp(context, TvDesignTokens.spaceSm + 2),
            dp(context, TvDesignTokens.spaceMd),
            dp(context, TvDesignTokens.spaceSm + 2),
        )
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            bottomMargin = dp(context, TvDesignTokens.spaceSm)
        }
        attachFocusScale(this)
    }

    /** 状态行卡片：surface 底 + 语义色描边。 */
    fun statusRow(context: Context, text: String, accent: Int): TextView =
        TextView(context).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, TvDesignTokens.labelSp)
            setTextColor(accent)
            background = roundedRect(
                context,
                TvDesignTokens.surface,
                TvDesignTokens.radiusSm,
                1,
                accent,
            )
            setPadding(
                dp(context, TvDesignTokens.spaceMd),
                dp(context, TvDesignTokens.spaceSm + 2),
                dp(context, TvDesignTokens.spaceMd),
                dp(context, TvDesignTokens.spaceSm + 2),
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(context, TvDesignTokens.spaceSm)
            }
        }

    /** surface 圆角面板容器，用于把信息分区做成卡片层次。 */
    fun surfacePanel(
        context: Context,
        orientation: Int = LinearLayout.VERTICAL,
        paddingDp: Int = TvDesignTokens.spaceLg,
    ): LinearLayout = LinearLayout(context).apply {
        this.orientation = orientation
        background = roundedRect(context, TvDesignTokens.surface, TvDesignTokens.radiusLg)
        setPadding(
            dp(context, paddingDp),
            dp(context, paddingDp),
            dp(context, paddingDp),
            dp(context, paddingDp),
        )
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    }
}
