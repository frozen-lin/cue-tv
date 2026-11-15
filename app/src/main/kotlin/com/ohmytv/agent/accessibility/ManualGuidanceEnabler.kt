package com.ohmytv.agent.accessibility

import com.ohmytv.core.status.AccessibilityEnableResult
import com.ohmytv.core.status.AccessibilityEnabler

/**
 * 无法自动启用时返回 adb 授权指引。
 *
 * 由 [AccessibilityEnablerSelector] 在未授权直接写入且 Shizuku 不可用时选中。
 */
class ManualGuidanceEnabler(
    private val componentName: String,
) : AccessibilityEnabler {

    override suspend fun enable(): AccessibilityEnableResult =
        AccessibilityEnableResult.Failure(guidance())

    private fun guidance(): String {
        val packageName = componentName.substringBefore('/')
        return "无法启用无障碍服务。请在电脑上执行一次：\n" +
            "adb shell pm grant $packageName android.permission.WRITE_SECURE_SETTINGS\n" +
            "或先激活 Shizuku 后重试。"
    }
}
