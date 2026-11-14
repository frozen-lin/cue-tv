package com.ohmytv.agent.accessibility

import android.accessibilityservice.AccessibilityService
import android.util.Log
import com.ohmytv.core.device.ActionResult
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.DeviceCapabilities
import com.ohmytv.core.device.DeviceChannel
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.DeviceStatus
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.Screenshot
import com.ohmytv.core.device.SwipeDirection
import com.ohmytv.protocol.DeviceLimits
import com.ohmytv.server.TvAgentConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private const val MAX_ANCESTOR_DEPTH = 8

internal const val ACCESSIBILITY_DISABLED_MESSAGE = "无障碍服务未启用"
internal const val ACCESSIBILITY_ACTIVATION_HINT =
    "在电视上打开 设置 > 无障碍 > ohMyTV 无障碍控制，开启服务后回到本页重试。"

/**
 * 纯无障碍控制通道。
 *
 * 能力范围：读取 UI 树、点击节点或坐标、滑动、设置文本、返回和主页、启动白名单应用。
 * 不能注入方向键、截图或读取媒体状态；这些能力由工单 04 的 Shizuku 通道补齐。
 */
internal class AccessibilityDeviceGateway(
    private val sessionProvider: () -> AccessibilitySession?,
    private val config: TvAgentConfig,
) : DeviceGateway {

    override fun status(): DeviceStatus {
        val session = sessionProvider()
        if (session == null) {
            return DeviceStatus(
                channel = DeviceChannel.NONE,
                available = false,
                message = ACCESSIBILITY_DISABLED_MESSAGE,
                activationHint = ACCESSIBILITY_ACTIVATION_HINT,
            )
        }
        return DeviceStatus(
            channel = DeviceChannel.ACCESSIBILITY,
            available = true,
            accessibilityAvailable = true,
            capabilities = DeviceCapabilities(
                observe = true,
                tap = true,
                setText = true,
                pressKey = true,
                launchApp = true,
                swipe = true,
            ),
            message = "无障碍通道已就绪，按键仅支持返回和主页",
            screenSize = session.screenSize(),
        )
    }

    override suspend fun launchApp(packageName: String): ActionResult {
        val session = sessionProvider() ?: return disabled()
        if (!config.isLaunchAllowed(packageName)) {
            return failure("不允许启动该应用")
        }
        return when (session.launchPackage(packageName)) {
            LaunchOutcome.LAUNCHED -> success()
            LaunchOutcome.NOT_FOUND -> failure("未找到应用 $packageName")
            LaunchOutcome.FAILED -> failure("启动应用失败")
        }
    }

    override suspend fun observe(): Observation {
        val session = sessionProvider() ?: return disabledObservation()
        val window = session.activeWindow()
            ?: return Observation(
                timestampMs = System.currentTimeMillis(),
                error = "无法读取当前界面，请确认电视屏幕已点亮后重试",
            )
        if (isProtected(window.packageName)) {
            window.root.recycle()
            return protectedObservation(window.packageName)
        }
        return runCatching {
            UiTreeSnapshotter.snapshot(
                root = window.root,
                packageName = window.packageName,
                timestampMs = System.currentTimeMillis(),
            )
        }.onFailure {
            Log.w(TAG, "读取 UI 树失败", it)
        }.getOrElse {
            Observation(
                timestampMs = System.currentTimeMillis(),
                error = "读取当前界面失败，请重试",
            )
        }
    }

    override suspend fun tap(
        nodeId: String?,
        x: Int?,
        y: Int?,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
        expectedObservation: Observation?,
    ): ActionResult {
        val session = sessionProvider() ?: return disabled()
        if (nodeId.isNullOrBlank()) {
            if (x == null || y == null) {
                return failure("需要节点 ID 或坐标")
            }
            val screen = session.screenSize() ?: return failure("无法获取屏幕尺寸")
            if (x !in 0 until screen.width || y !in 0 until screen.height) {
                return failure("坐标超出屏幕范围")
            }
            val window = session.activeWindow()
            if (window != null) {
                val protected = isProtected(window.packageName)
                window.root.recycle()
                if (protected) {
                    return protectedFailure()
                }
            }
            return if (session.dispatchGesture(SessionGesture.Tap(x, y))) {
                success()
            } else {
                failure("点击失败，请重试")
            }
        }
        val path = NodePath.parse(nodeId) ?: return failure("节点 ID 格式不正确")
        val window = session.activeWindow() ?: return failure("无法读取当前界面，请刷新后重试")
        if (isProtected(window.packageName)) {
            window.root.recycle()
            return protectedFailure()
        }
        val node = UiNodeLocator.find(window.root, path)
            ?: return failure("节点不存在，请刷新界面后重试")
        return try {
            when {
                !matchesExpectation(node, expectedText, expectedResourceId, expectedBounds) ->
                    failure("界面已变化，请刷新后重试")

                clickWithAncestors(node) -> success()
                else -> failure("节点不可点击")
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "点击节点失败：$nodeId", error)
            failure("点击失败，请重试")
        } finally {
            node.recycle()
        }
    }

    override suspend fun setText(
        nodeId: String,
        text: String,
        submit: Boolean,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
    ): ActionResult {
        if (text.length > DeviceLimits.MAX_SET_TEXT_LENGTH) {
            return failure("文本不能超过 ${DeviceLimits.MAX_SET_TEXT_LENGTH} 个字符")
        }
        val session = sessionProvider() ?: return disabled()
        val path = NodePath.parse(nodeId) ?: return failure("节点 ID 格式不正确")
        val window = session.activeWindow() ?: return failure("无法读取当前界面，请刷新后重试")
        if (isProtected(window.packageName)) {
            window.root.recycle()
            return protectedFailure()
        }
        val node = UiNodeLocator.find(window.root, path)
            ?: return failure("节点不存在，请刷新界面后重试")
        return try {
            if (!matchesExpectation(node, expectedText, expectedResourceId, expectedBounds)) {
                failure("界面已变化，请刷新后重试")
            } else if (node.performSetText(text)) {
                // 无障碍通道不能注入确认键；提交必须由复合通道用 Shizuku 完成。
                if (submit) {
                    ActionResult(
                        success = false,
                        error = "已输入文本，但无障碍通道无法提交，请启用 Shizuku 通道后重试",
                        unsupported = true,
                        reason = "submit_requires_shizuku",
                    )
                } else {
                    success()
                }
            } else {
                failure("节点不接受文本输入")
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "设置文本失败：$nodeId", error)
            failure("设置文本失败，请重试")
        } finally {
            node.recycle()
        }
    }

    override suspend fun pressKey(key: Key, count: Int): ActionResult {
        val session = sessionProvider() ?: return disabled()
        if (count !in 1..10) {
            return failure("按键次数必须在 1..10 之间")
        }
        val action = when (key) {
            Key.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
            Key.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
            else -> return ActionResult(
                success = false,
                error = "无障碍通道不支持按键 ${key.name}，需要 Shizuku 通道",
                unsupported = true,
                reason = "key_requires_shizuku",
            )
        }
        repeat(count) {
            if (!session.performGlobalAction(action)) {
                return failure("系统拒绝了 ${key.name} 操作")
            }
        }
        return success()
    }

    override suspend fun swipe(direction: SwipeDirection, durationMs: Long): ActionResult {
        val session = sessionProvider() ?: return disabled()
        val window = session.activeWindow()
        if (window != null) {
            val protected = isProtected(window.packageName)
            window.root.recycle()
            if (protected) {
                return protectedFailure()
            }
        }
        val screen = session.screenSize() ?: return failure("无法获取屏幕尺寸")
        val centerX = screen.width / 2
        val centerY = screen.height / 2
        val deltaX = screen.width / 4
        val deltaY = screen.height / 4
        val gesture = when (direction) {
            SwipeDirection.UP ->
                SessionGesture.Swipe(centerX, centerY + deltaY, centerX, centerY - deltaY, durationMs)

            SwipeDirection.DOWN ->
                SessionGesture.Swipe(centerX, centerY - deltaY, centerX, centerY + deltaY, durationMs)

            SwipeDirection.LEFT ->
                SessionGesture.Swipe(centerX + deltaX, centerY, centerX - deltaX, centerY, durationMs)

            SwipeDirection.RIGHT ->
                SessionGesture.Swipe(centerX - deltaX, centerY, centerX + deltaX, centerY, durationMs)
        }
        return if (session.dispatchGesture(gesture)) success() else failure("滑动失败，请重试")
    }

    override suspend fun screenshot(reason: String): Screenshot =
        Screenshot(bytes = null, isBlack = true, error = "无障碍通道不支持截图")

    override suspend fun mediaState(): MediaState =
        MediaState(playbackState = PlaybackState.UNKNOWN)

    override suspend fun waitFor(ms: Long) {
        delay(ms.coerceIn(0L, 10_000L))
    }

    private fun matchesExpectation(
        node: AccessibilityNode,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
    ): Boolean {
        if (expectedResourceId != null && node.viewIdResourceName != expectedResourceId) {
            return false
        }
        if (expectedText != null) {
            val nodeText = node.text?.trim()
            val description = node.contentDescription?.trim()
            if (nodeText != expectedText && description != expectedText) {
                return false
            }
        }
        if (expectedBounds != null && !boundsMatch(node.boundsInScreen, expectedBounds)) {
            return false
        }
        return true
    }

    /**
     * 允许少量位置漂移：点击中心仍落在新节点内，且新旧区域至少重叠一半。
     * 这样既能拒绝换页后的错误节点，又不会被焦点动画的小幅缩放误伤。
     */
    private fun boundsMatch(actual: Bounds, expected: Bounds): Boolean {
        val expectedWidth = expected.right - expected.left
        val expectedHeight = expected.bottom - expected.top
        if (expectedWidth <= 0 || expectedHeight <= 0) {
            return false
        }
        val centerX = (expected.left.toLong() + expected.right) / 2
        val centerY = (expected.top.toLong() + expected.bottom) / 2
        if (centerX !in actual.left.toLong() until actual.right ||
            centerY !in actual.top.toLong() until actual.bottom
        ) {
            return false
        }
        val overlapWidth = minOf(actual.right, expected.right) - maxOf(actual.left, expected.left)
        val overlapHeight = minOf(actual.bottom, expected.bottom) - maxOf(actual.top, expected.top)
        if (overlapWidth <= 0 || overlapHeight <= 0) {
            return false
        }
        val overlap = overlapWidth.toLong() * overlapHeight
        val expectedArea = expectedWidth.toLong() * expectedHeight
        return overlap * 2 >= expectedArea
    }

    private fun clickWithAncestors(node: AccessibilityNode): Boolean {
        if (node.isClickable && node.performClick()) {
            return true
        }
        if (node.isFocusable) {
            node.performFocus()
        }
        var ancestor = node.parent()
        var depth = 0
        while (ancestor != null && depth < MAX_ANCESTOR_DEPTH) {
            val clicked = ancestor.isClickable && ancestor.performClick()
            val parent = ancestor.parent()
            ancestor.recycle()
            if (clicked) {
                return true
            }
            ancestor = parent
            depth += 1
        }
        return false
    }

    private fun isProtected(packageName: String?): Boolean =
        packageName != null && packageName == config.protectedPackageName

    private fun protectedObservation(packageName: String?): Observation = Observation(
        packageName = packageName,
        timestampMs = System.currentTimeMillis(),
        error = "不允许读取电视端设置页",
    )

    private fun protectedFailure(): ActionResult =
        failure("不允许操作电视端设置页，请在电视上手动修改配置")

    private fun disabled(): ActionResult =
        failure(ACCESSIBILITY_DISABLED_MESSAGE, hint = ACCESSIBILITY_ACTIVATION_HINT)

    private fun disabledObservation(): Observation = Observation(
        timestampMs = System.currentTimeMillis(),
        error = "$ACCESSIBILITY_DISABLED_MESSAGE。$ACCESSIBILITY_ACTIVATION_HINT",
    )

    private fun success(): ActionResult = ActionResult(success = true)

    private fun failure(message: String, hint: String? = null): ActionResult =
        ActionResult(success = false, error = if (hint == null) message else "$message。$hint")

    private companion object {
        const val TAG = "TvAccessibility"
    }
}
