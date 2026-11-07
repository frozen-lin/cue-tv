package com.onmytv.agent

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView

/**
 * TV 执行器入口。行走骨架阶段只显示启动提示，
 * 后续由 01 工单替换为二维码与连接状态主页。
 */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = TextView(this).apply {
            text = getString(R.string.starting)
            textSize = 28f
            gravity = Gravity.CENTER
        }
        setContentView(view)
    }
}
