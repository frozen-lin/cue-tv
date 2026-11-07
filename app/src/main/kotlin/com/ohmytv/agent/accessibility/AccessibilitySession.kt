package com.ohmytv.agent.accessibility

import android.content.Intent
import android.util.Log

/** 当前活动窗口及其包名。 */
internal data class ActiveWindow(
    val root: AccessibilityNode,
    val packageName: String?,
)

internal enum class LaunchOutcome {
    LAUNCHED,
    NOT_FOUND,
    FAILED,
}

/**
 * 无障碍会话的最小抽象。
 *
 * 真实实现见 [ServiceAccessibilitySession]，测试可以用假会话替换，
 * 从而在不启动 Android 服务的情况下验证网关的校验与错误分支。
 */
internal interface AccessibilitySession {
    fun activeWindow(): ActiveWindow?

    fun launchPackage(packageName: String): LaunchOutcome

    fun performGlobalAction(action: Int): Boolean
}

/** 把 [TvAccessibilityService] 适配成可测试的会话接口。 */
internal class ServiceAccessibilitySession(
    private val service: TvAccessibilityService,
) : AccessibilitySession {

    override fun activeWindow(): ActiveWindow? {
        val root = runCatching { service.rootInActiveWindow }
            .onFailure { Log.w(TAG, "读取当前活动窗口失败", it) }
            .getOrNull()
            ?: return null
        return ActiveWindow(
            root = AndroidAccessibilityNode(root),
            packageName = root.packageName?.toString(),
        )
    }

    override fun launchPackage(packageName: String): LaunchOutcome {
        val intent = service.packageManager.getLaunchIntentForPackage(packageName)
            ?: return LaunchOutcome.NOT_FOUND
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            service.startActivity(intent)
            LaunchOutcome.LAUNCHED
        } catch (error: Exception) {
            Log.w(TAG, "启动应用失败：$packageName", error)
            LaunchOutcome.FAILED
        }
    }

    override fun performGlobalAction(action: Int): Boolean =
        runCatching { service.performGlobalAction(action) }
            .onFailure { Log.w(TAG, "执行全局动作失败：$action", it) }
            .getOrDefault(false)

    private companion object {
        const val TAG = "TvAccessibility"
    }
}
