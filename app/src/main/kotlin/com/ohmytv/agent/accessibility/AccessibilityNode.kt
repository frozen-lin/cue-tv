package com.ohmytv.agent.accessibility

import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import com.ohmytv.core.device.Bounds

/**
 * 无障碍节点的最小抽象。
 *
 * 把 [AccessibilityNodeInfo] 包在这一层后面，UI 树遍历与节点定位可以在
 * JVM 单元测试里用假节点验证，不需要真机或 Robolectric。
 */
internal interface AccessibilityNode {
    val text: String?
    val contentDescription: String?
    val viewIdResourceName: String?
    val className: String?
    val isClickable: Boolean
    val isFocusable: Boolean
    val isFocused: Boolean
    val isVisibleToUser: Boolean
    val isPassword: Boolean
    val boundsInScreen: Bounds
    val childCount: Int

    fun child(index: Int): AccessibilityNode?

    fun parent(): AccessibilityNode?

    fun performClick(): Boolean

    fun performFocus(): Boolean

    fun performSetText(text: String): Boolean

    fun recycle()
}

/** [AccessibilityNode] 的 Android 实现。 */
internal class AndroidAccessibilityNode(
    private val node: AccessibilityNodeInfo,
) : AccessibilityNode {
    override val text: String?
        get() = node.text?.toString()

    override val contentDescription: String?
        get() = node.contentDescription?.toString()

    override val viewIdResourceName: String?
        get() = node.viewIdResourceName

    override val className: String?
        get() = node.className?.toString()

    override val isClickable: Boolean
        get() = node.isClickable

    override val isFocusable: Boolean
        get() = node.isFocusable

    override val isFocused: Boolean
        get() = node.isFocused

    override val isVisibleToUser: Boolean
        get() = node.isVisibleToUser

    override val isPassword: Boolean
        get() = node.isPassword

    override val boundsInScreen: Bounds
        get() {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            return Bounds(rect.left, rect.top, rect.right, rect.bottom)
        }

    override val childCount: Int
        get() = node.childCount

    override fun child(index: Int): AccessibilityNode? =
        node.getChild(index)?.let(::AndroidAccessibilityNode)

    override fun parent(): AccessibilityNode? =
        node.parent?.let(::AndroidAccessibilityNode)

    override fun performClick(): Boolean =
        node.performAction(AccessibilityNodeInfo.ACTION_CLICK)

    override fun performFocus(): Boolean =
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)

    override fun performSetText(text: String): Boolean {
        val arguments = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                text,
            )
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
    }

    override fun recycle() {
        node.recycle()
    }
}
