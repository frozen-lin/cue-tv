package com.onmytv.mockapp

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView

/**
 * 假影视仓入口。02 工单会把这里扩展为搜索、结果、
 * 详情、剧集、假播放器和弹窗场景。
 */
class MockHomeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = TextView(this).apply {
            text = getString(R.string.mock_home_placeholder)
            textSize = 28f
            gravity = Gravity.CENTER
        }
        setContentView(view)
    }
}
