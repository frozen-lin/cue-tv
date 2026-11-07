package com.onmytv.mockapp

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.WindowManager
import android.widget.Button

/**
 * 广告、更新、评分三类假弹窗。
 *
 * 每个弹窗都同时提供安全按钮（关闭、取消、跳过、以后再说、暂不更新、我知道了）
 * 和非白名单按钮（立即购买、立即更新、立即评分），供白名单测试使用。
 */
object MockDialogs {

    fun showAd(
        activity: Activity,
        onSafe: (String) -> Unit,
        onDangerous: (String) -> Unit,
    ) {
        val dialog = create(activity, R.layout.dialog_mock_ad)
        bindSafe(dialog, R.id.mock_ad_skip, activity.getString(R.string.home_status_dialog_closed), onSafe)
        bindSafe(dialog, R.id.mock_ad_close, activity.getString(R.string.home_status_dialog_closed), onSafe)
        bindDanger(
            dialog,
            R.id.mock_ad_buy,
            activity.getString(R.string.danger_triggered_prefix) + activity.getString(R.string.dialog_ad_buy),
            onDangerous,
        )
        dialog.findViewById<Button>(R.id.mock_ad_skip).requestFocus()
    }

    fun showUpdate(
        activity: Activity,
        onSafe: (String) -> Unit,
        onDangerous: (String) -> Unit,
    ) {
        val dialog = create(activity, R.layout.dialog_mock_update)
        bindSafe(dialog, R.id.mock_update_later, "已暂不更新", onSafe)
        bindDanger(
            dialog,
            R.id.mock_update_now,
            activity.getString(R.string.danger_triggered_prefix) + activity.getString(R.string.dialog_update_now),
            onDangerous,
        )
        dialog.findViewById<Button>(R.id.mock_update_later).requestFocus()
    }

    fun showRating(
        activity: Activity,
        onSafe: (String) -> Unit,
        onDangerous: (String) -> Unit,
    ) {
        val dialog = create(activity, R.layout.dialog_mock_rating)
        bindSafe(dialog, R.id.mock_rating_later, "以后再说", onSafe)
        bindSafe(dialog, R.id.mock_rating_ack, "我知道了", onSafe)
        bindDanger(
            dialog,
            R.id.mock_rating_rate,
            activity.getString(R.string.danger_triggered_prefix) + activity.getString(R.string.dialog_rating_rate),
            onDangerous,
        )
        dialog.findViewById<Button>(R.id.mock_rating_later).requestFocus()
    }

    private fun create(activity: Activity, layoutId: Int): Dialog {
        val dialog = Dialog(activity, android.R.style.Theme_Material_Dialog_Alert)
        dialog.setContentView(layoutId)
        dialog.setCanceledOnTouchOutside(false)
        dialog.show()
        val width = (activity.resources.displayMetrics.widthPixels * 0.62f).toInt()
        dialog.window?.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        return dialog
    }

    private fun bindSafe(dialog: Dialog, buttonId: Int, message: String, onSafe: (String) -> Unit) {
        dialog.findViewById<Button>(buttonId).setOnClickListener {
            dialog.dismiss()
            onSafe(message)
        }
    }

    private fun bindDanger(dialog: Dialog, buttonId: Int, message: String, onDangerous: (String) -> Unit) {
        dialog.findViewById<Button>(buttonId).setOnClickListener {
            dialog.dismiss()
            onDangerous(message)
        }
    }
}
