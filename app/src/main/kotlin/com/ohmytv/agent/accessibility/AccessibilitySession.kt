package com.ohmytv.agent.accessibility

import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.util.Log
import com.ohmytv.core.device.ScreenSize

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

/** 无障碍手势的最小描述，测试可以断言派发的坐标。 */
internal sealed interface SessionGesture {
    data class Tap(val x: Int, val y: Int) : SessionGesture

    data class Swipe(
        val fromX: Int,
        val fromY: Int,
        val toX: Int,
        val toY: Int,
        val durationMs: Long,
    ) : SessionGesture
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

    /** 派发点击或滑动手势；返回是否已交给系统执行。 */
    fun dispatchGesture(gesture: SessionGesture): Boolean

    fun screenSize(): ScreenSize?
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

    override fun dispatchGesture(gesture: SessionGesture): Boolean {
        val path = Path()
        val durationMs = when (gesture) {
            is SessionGesture.Tap -> {
                path.moveTo(gesture.x.toFloat(), gesture.y.toFloat())
                TAP_DURATION_MS
            }

            is SessionGesture.Swipe -> {
                path.moveTo(gesture.fromX.toFloat(), gesture.fromY.toFloat())
                path.lineTo(gesture.toX.toFloat(), gesture.toY.toFloat())
                gesture.durationMs.coerceIn(1L, MAX_GESTURE_DURATION_MS)
            }
        }
        val description = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs))
            .build()
        return runCatching { service.dispatchGesture(description, null, null) }
            .onFailure { Log.w(TAG, "派发手势失败", it) }
            .getOrDefault(false)
    }

    override fun screenSize(): ScreenSize? {
        val metrics = service.resources.displayMetrics
        return ScreenSize(metrics.widthPixels, metrics.heightPixels)
    }

    private companion object {
        const val TAG = "TvAccessibility"
        const val TAP_DURATION_MS: Long = 50L
        const val MAX_GESTURE_DURATION_MS: Long = 60_000L
    }
}
