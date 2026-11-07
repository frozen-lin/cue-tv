package com.onmytv.mockapp

import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 搜索结果卡片，模拟真实影视仓的两段式选择：
 * 第一次点击只聚焦，第二次点击才进入详情页；
 * 已经聚焦时按 DPAD_CENTER 或回车直接进入详情页。
 */
class MockResultCard @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    private val titleView: TextView
    private val badgeView: TextView
    private var activationArmed = false
    private var onOpen: (() -> Unit)? = null

    init {
        orientation = VERTICAL
        setPadding(28, 24, 28, 24)
        setBackgroundResource(R.drawable.mock_card_background)
        isFocusable = true
        isFocusableInTouchMode = true
        isClickable = true
        LayoutInflater.from(context).inflate(R.layout.item_mock_result, this, true)
        titleView = findViewById(R.id.mock_result_title)
        badgeView = findViewById(R.id.mock_result_badge)
    }

    /** 绑定固定数据，并注册进入详情页的回调。 */
    fun bind(item: MockCatalogItem, onOpen: () -> Unit) {
        this.onOpen = onOpen
        titleView.text = item.title
        badgeView.text = "${item.source.name} · ${item.source.badge}"
        contentDescription = "${item.title}，来源 ${item.source.name}"
    }

    override fun performClick(): Boolean {
        if (!activationArmed) {
            activationArmed = true
            isSelected = true
            requestFocus()
        } else {
            onOpen?.invoke()
        }
        return super.performClick()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            onOpen?.invoke()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
