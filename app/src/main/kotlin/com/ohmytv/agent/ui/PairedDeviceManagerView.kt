package com.ohmytv.agent.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.ohmytv.agent.R

/**
 * 已配对设备管理页：主页只留入口，这里承载列表、淘汰记录与移除确认。
 *
 * 移除按钮按渲染顺序记录，重建时把焦点放回原位置，避免遥控器焦点掉到空白页。
 */
class PairedDeviceManagerView(
    private val context: Context,
    onBack: () -> Unit,
    private val onRemove: (PairedDeviceRow) -> Unit,
) {
    val root: LinearLayout
    private val evictionView: TextView
    private val cardContainer: LinearLayout
    private val backButton: Button
    private val removeButtons = mutableListOf<Button>()
    private var signature: String? = null

    init {
        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(TvDesignTokens.ground)
            visibility = View.GONE
            val padH = TvControls.dp(context, TvDesignTokens.overscanHorizontal)
            val padV = TvControls.dp(context, TvDesignTokens.overscanVertical)
            setPadding(padH, padV, padH, padV)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            TvControls.label(
                context,
                context.getString(R.string.paired_devices_title),
                TvDesignTokens.titleLargeSp,
                TvDesignTokens.ink,
                bold = true,
                spacingTopDp = 0,
            ).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            },
        )
        backButton = TvControls.button(context, context.getString(R.string.paired_devices_back)) {
            onBack()
        }
        header.addView(backButton)
        root.addView(header)
        evictionView = TvControls.label(
            context,
            "",
            TvDesignTokens.captionSp,
            TvDesignTokens.warning,
            spacingTopDp = TvDesignTokens.spaceMd,
        )
        root.addView(evictionView)
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        cardContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(cardContainer)
        root.addView(scroll)
    }

    val isVisible: Boolean get() = root.visibility == View.VISIBLE

    fun show() {
        root.visibility = View.VISIBLE
        backButton.requestFocus()
    }

    fun hide() {
        root.visibility = View.GONE
    }

    fun render(state: PairedDeviceListState) {
        val nextSignature = state.rows.joinToString("|") {
            "${it.deviceId}/${it.displayName}/${it.pairedAtText}"
        } + "#" + state.autoEvictionDeviceName.orEmpty()
        if (nextSignature == signature) {
            return
        }
        val focusedIndex = removeButtons.indexOfFirst { it.hasFocus() }
        signature = nextSignature
        evictionView.text = state.autoEvictionDeviceName?.let {
            context.getString(R.string.paired_devices_evicted_format, it)
        }.orEmpty()
        evictionView.visibility = if (state.autoEvictionDeviceName == null) View.GONE else View.VISIBLE

        cardContainer.removeAllViews()
        removeButtons.clear()
        if (state.isEmpty) {
            cardContainer.addView(
                TvControls.label(
                    context,
                    context.getString(R.string.paired_devices_empty),
                    TvDesignTokens.bodySp,
                    TvDesignTokens.muted,
                    spacingTopDp = TvDesignTokens.spaceLg,
                ),
            )
        } else {
            state.rows.chunked(2).forEach { pair ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.TOP
                }
                pair.forEach { device ->
                    row.addView(buildCard(device, onRemove))
                }
                cardContainer.addView(row)
            }
        }
        if (focusedIndex >= 0) {
            (removeButtons.getOrNull(focusedIndex) ?: backButton).requestFocus()
        }
    }

    private fun buildCard(device: PairedDeviceRow, onRemove: (PairedDeviceRow) -> Unit): View {
        val card = TvControls.surfacePanel(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = TvControls.dp(context, TvDesignTokens.spaceMd)
                topMargin = TvControls.dp(context, TvDesignTokens.spaceMd)
            }
        }
        card.addView(
            TvControls.label(
                context,
                context.getString(
                    R.string.paired_devices_row_format,
                    device.displayName,
                    device.pairedAtText,
                ),
                TvDesignTokens.bodySp,
                TvDesignTokens.ink,
                bold = true,
                spacingTopDp = 0,
            ),
        )
        val removeButton = TvControls.button(
            context,
            context.getString(R.string.paired_devices_remove),
            TvControls.ButtonStyle.Deny,
        ) { onRemove(device) }
        removeButtons += removeButton
        card.addView(removeButton)
        return card
    }

    fun showRemoveConfirmation(device: PairedDeviceRow, onConfirmed: () -> Unit) {
        val dialog = Dialog(context)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val panel = TvControls.surfacePanel(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                TvControls.dp(context, REMOVE_DIALOG_WIDTH_DP),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        panel.addView(
            TvControls.label(
                context,
                context.getString(R.string.paired_devices_remove_title),
                TvDesignTokens.titleSp,
                TvDesignTokens.ink,
                bold = true,
                spacingTopDp = 0,
            ),
        )
        panel.addView(
            TvControls.label(
                context,
                context.getString(R.string.paired_devices_remove_message, device.displayName),
                TvDesignTokens.bodySp,
                TvDesignTokens.muted,
            ),
        )
        val cancelButton = TvControls.button(
            context,
            context.getString(R.string.paired_devices_remove_cancel),
        ) { dialog.dismiss() }
        val confirmButton = TvControls.button(
            context,
            context.getString(R.string.paired_devices_remove_confirm),
            TvControls.ButtonStyle.Deny,
        ) {
            dialog.dismiss()
            onConfirmed()
        }
        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        actions.addView(cancelButton)
        actions.addView(confirmButton)
        panel.addView(actions)
        dialog.setContentView(panel)
        dialog.show()
        // 移除是不可逆操作，遥控器误按代价高，默认焦点落在取消上。
        cancelButton.requestFocus()
    }

    private companion object {
        const val REMOVE_DIALOG_WIDTH_DP = 720
    }
}
