package com.ohmytv.mockapp

import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 搜索结果卡片，模拟真实影视仓的两段式选择：
 * 未聚焦时第一次点击只聚焦；已聚焦时再次点击才进入详情页。
 * 已经聚焦时按 DPAD_CENTER 或回车也直接进入详情页。
 *
 * 选中状态完全由焦点驱动：失焦即取消选中，父容器负责保证同一时间只有一张卡片选中。
 */
class MockResultCard @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    private val titleView: TextView
    private val badgeView: TextView
    private var onOpen: (() -> Unit)? = null

    /** 焦点变化回调，供父容器清理其它卡片的选中态。 */
    var onFocusChanged: ((Boolean) -> Unit)? = null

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
        setOnFocusChangeListener { _, hasFocus ->
            isSelected = hasFocus
            onFocusChanged?.invoke(hasFocus)
        }
    }

    /** 绑定固定数据，并注册进入详情页的回调。 */
    fun bind(item: MockCatalogItem, onOpen: () -> Unit) {
        this.onOpen = onOpen
        titleView.text = item.title
        badgeView.text = "${item.source.name} · ${item.source.badge}"
        contentDescription = context.getString(
            R.string.result_card_content_description,
            item.title,
            item.source.name,
        )
    }

    override fun performClick(): Boolean {
        if (hasFocus()) {
            onOpen?.invoke()
        } else {
            requestFocus()
        }
        return super.performClick()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            if (event.repeatCount == 0) {
                onOpen?.invoke()
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
