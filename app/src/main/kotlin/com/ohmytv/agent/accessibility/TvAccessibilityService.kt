package com.ohmytv.agent.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * 读取 UI 树并执行点击/返回/主页的无障碍服务。
 *
 * 只保存当前运行实例供 [AccessibilityDeviceGateway] 使用，
 * 不注册事件监听，避免持续唤醒耗电。
 */
class TvAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 事件驱动不是本阶段的观测方式，Agent 会按需读取当前窗口。
    }

    override fun onInterrupt() {
        // 无需中断任何持续动作。
    }

    override fun onUnbind(intent: Intent?): Boolean {
        clearInstance()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        clearInstance()
        super.onDestroy()
    }

    private fun clearInstance() {
        if (instance === this) {
            instance = null
        }
    }

    companion object {
        @Volatile
        private var instance: TvAccessibilityService? = null

        /** 无障碍服务已连接时返回实例，否则返回 null。 */
        fun current(): TvAccessibilityService? = instance
    }
}
