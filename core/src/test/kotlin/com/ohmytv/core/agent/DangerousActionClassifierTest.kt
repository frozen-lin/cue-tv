package com.ohmytv.core.agent

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class DangerousActionClassifierTest {

    @Test
    fun `点击立即购买判定为支付类危险动作`() {
        val page = observation(node("0.1", text = "立即购买", clickable = true))

        val action = DangerousActionClassifier.classify(
            toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
            page,
        )

        assertEquals(DangerousActionCategory.PAYMENT_MEMBERSHIP, action?.category)
    }

    @Test
    fun `普通会员介绍文本不会误判`() {
        val page = observation(node("0.1", text = "会员可享受高清画质", clickable = false))

        val action = DangerousActionClassifier.classify(
            toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
            page,
        )

        assertNull(action)
    }

    @Test
    fun `点击登录按钮判定为登录类危险动作`() {
        val page = observation(node("0.1", text = "登录", clickable = true))

        val action = DangerousActionClassifier.classify(
            toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
            page,
        )

        assertEquals(DangerousActionCategory.LOGIN_LOGOUT, action?.category)
    }

    @Test
    fun `确认键落在系统设置焦点上需要确认`() {
        val page = observation(node("0.1", text = "系统设置", focused = true))

        val action = DangerousActionClassifier.classify(
            toolCall("press_key", arguments("key" to stringArg("DPAD_CENTER"))),
            page,
        )

        assertEquals(DangerousActionCategory.SYSTEM_SETTINGS, action?.category)
    }

    @Test
    fun `返回键不触发危险分类`() {
        val page = observation(node("0.1", text = "系统设置", focused = true))

        val action = DangerousActionClassifier.classify(
            toolCall("press_key", arguments("key" to stringArg("BACK"))),
            page,
        )

        assertNull(action)
    }

    @Test
    fun `不同节点的签名不同且同一节点签名稳定`() {
        val page = observation(
            node("0.1", text = "购买", clickable = true),
            node("0.2", text = "购买", clickable = true),
        )
        val first = DangerousActionClassifier.classify(
            toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
            page,
        )
        val second = DangerousActionClassifier.classify(
            toolCall("tap", arguments("nodeId" to stringArg("0.2"))),
            page,
        )
        val repeated = DangerousActionClassifier.classify(
            toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
            page,
        )

        assertNotEquals(first?.signature, second?.signature)
        assertEquals(first?.signature, repeated?.signature)
    }

    @Test
    fun `没有观测上下文时不分类`() {
        assertNull(DangerousActionClassifier.classify(toolCall("tap"), null))
    }

    @Test
    fun `坐标点击命中危险节点时仍要求确认`() {
        val page = observation(node("0.1", text = "立即购买", clickable = true))

        val action = DangerousActionClassifier.classify(
            toolCall("tap", arguments("x" to intArg(50), "y" to intArg(50))),
            page,
        )

        assertEquals(DangerousActionCategory.PAYMENT_MEMBERSHIP, action?.category)
    }

    @Test
    fun `坐标没有命中节点时不分类由工具层拒绝`() {
        val page = observation(node("0.1", text = "首页"))

        val action = DangerousActionClassifier.classify(
            toolCall("tap", arguments("x" to intArg(5000), "y" to intArg(5000))),
            page,
        )

        assertNull(action)
    }

    @Test
    fun `危险文案在子节点时也能识别`() {
        val container = com.ohmytv.core.device.UiNode(
            nodeId = "0.1",
            bounds = com.ohmytv.core.device.Bounds(0, 0, 200, 100),
            clickable = true,
        )
        val child = com.ohmytv.core.device.UiNode(
            nodeId = "0.1.0",
            text = "立即购买",
            bounds = com.ohmytv.core.device.Bounds(10, 10, 100, 50),
        )
        val page = com.ohmytv.core.device.Observation(nodes = listOf(container, child))

        val action = DangerousActionClassifier.classify(
            toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
            page,
        )

        assertEquals(DangerousActionCategory.PAYMENT_MEMBERSHIP, action?.category)
    }

    @Test
    fun `提交文本时检查焦点控件是否危险`() {
        val page = observation(node("0.1", text = "立即登录", focused = true))

        val action = DangerousActionClassifier.classify(
            toolCall(
                "set_text",
                arguments(
                    "nodeId" to stringArg("0.2"),
                    "text" to stringArg("abc"),
                    "submit" to boolArg(true),
                ),
            ),
            page,
        )

        assertEquals(DangerousActionCategory.LOGIN_LOGOUT, action?.category)
    }
}
