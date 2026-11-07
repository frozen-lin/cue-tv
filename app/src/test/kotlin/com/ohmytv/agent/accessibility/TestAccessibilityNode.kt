package com.ohmytv.agent.accessibility

import com.ohmytv.core.device.Bounds

/** 无障碍节点的测试替身，记录被执行的点击、聚焦和文本操作。 */
internal class TestAccessibilityNode(
    override val text: String? = null,
    override val contentDescription: String? = null,
    override val viewIdResourceName: String? = null,
    override val className: String? = null,
    override val isClickable: Boolean = false,
    override val isFocusable: Boolean = false,
    override val isFocused: Boolean = false,
    override val isVisibleToUser: Boolean = true,
    override val isPassword: Boolean = false,
    override val boundsInScreen: Bounds = Bounds(0, 0, 100, 100),
    children: List<TestAccessibilityNode> = emptyList(),
    private val clickResult: Boolean = true,
    private val setTextResult: Boolean = true,
) : AccessibilityNode {
    private val childNodes: List<TestAccessibilityNode> = children.toList()
    private var parentNode: TestAccessibilityNode? = null

    init {
        childNodes.forEach { it.parentNode = this }
    }

    var recycled: Boolean = false
        private set

    var clickCount: Int = 0
        private set

    var focusCount: Int = 0
        private set

    var setTextValue: String? = null
        private set

    override val childCount: Int
        get() = childNodes.size

    override fun child(index: Int): AccessibilityNode? = childNodes.getOrNull(index)

    override fun parent(): AccessibilityNode? = parentNode

    override fun performClick(): Boolean {
        clickCount += 1
        return clickResult
    }

    override fun performFocus(): Boolean {
        focusCount += 1
        return true
    }

    override fun performSetText(text: String): Boolean {
        setTextValue = text
        return setTextResult
    }

    override fun recycle() {
        recycled = true
    }
}
