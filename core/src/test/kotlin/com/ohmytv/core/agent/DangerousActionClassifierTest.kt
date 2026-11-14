package com.ohmytv.core.agent

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 框架分类测试：验证通用层自带的匹配引擎、六类词表与安全关键逻辑。
 * 插件语义分类见 [PluginDangerousActionClassifierTest]。
 */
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

    @Test
    fun `账号安全操作判定为账号安全类`() {
        val page = observation(node("0.1", text = "修改密码", clickable = true))

        val action = DangerousActionClassifier.classify(
            toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
            page,
        )

        assertEquals(DangerousActionCategory.ACCOUNT_SECURITY, action?.category)
    }

    @Test
    fun `注销账号归入账号安全而不是普通登录`() {
        val page = observation(node("0.1", text = "注销账号", clickable = true))

        val action = DangerousActionClassifier.classify(
            toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
            page,
        )

        assertEquals(DangerousActionCategory.ACCOUNT_SECURITY, action?.category)
    }

    @Test
    fun `恢复出厂设置判定为系统设置`() {
        val page = observation(node("0.1", text = "恢复出厂设置", clickable = true))

        val action = DangerousActionClassifier.classify(
            toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
            page,
        )

        assertEquals(DangerousActionCategory.SYSTEM_SETTINGS, action?.category)
    }

    @Test
    fun `删除观看记录判定为删除内容`() {
        val page = observation(node("0.1", text = "删除观看记录", clickable = true))

        val action = DangerousActionClassifier.classify(
            toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
            page,
        )

        assertEquals(DangerousActionCategory.DELETE_CONTENT, action?.category)
    }

    @Test
    fun `工具名本身是危险动作时也分类`() {
        val action = DangerousActionClassifier.classify(toolCall("uninstall_app"))

        assertEquals(DangerousActionCategory.INSTALL_UNINSTALL, action?.category)
        assertTrue(action?.reason.orEmpty().isNotBlank())
    }

    @Test
    fun `参数文本包含强危险短语时分类`() {
        val page = observation(node("0.1", text = "搜索框", focused = true))

        val action = DangerousActionClassifier.classify(
            toolCall(
                "set_text",
                arguments(
                    "nodeId" to stringArg("0.1"),
                    "text" to stringArg("确认卸载 com.example"),
                    "submit" to boolArg(true),
                ),
            ),
            page,
        )

        assertEquals(DangerousActionCategory.INSTALL_UNINSTALL, action?.category)
    }

    @Test
    fun `普通搜索关键词里的会员字样不会误判`() {
        val page = observation(node("0.1", text = "搜索框", focused = true))

        val action = DangerousActionClassifier.classify(
            toolCall(
                "set_text",
                arguments(
                    "nodeId" to stringArg("0.1"),
                    "text" to stringArg("会员"),
                    "submit" to boolArg(true),
                ),
            ),
            page,
        )

        assertNull(action)
    }

    @Test
    fun `祖先节点文案包含危险操作时也分类`() {
        val container = com.ohmytv.core.device.UiNode(
            nodeId = "0.1",
            text = "开通会员",
            bounds = com.ohmytv.core.device.Bounds(0, 0, 300, 200),
        )
        val target = com.ohmytv.core.device.UiNode(
            nodeId = "0.1.0",
            text = "选项",
            bounds = com.ohmytv.core.device.Bounds(10, 10, 100, 50),
            clickable = true,
        )
        val page = com.ohmytv.core.device.Observation(nodes = listOf(container, target))

        val action = DangerousActionClassifier.classify(
            toolCall("tap", arguments("nodeId" to stringArg("0.1.0"))),
            page,
        )

        assertEquals(DangerousActionCategory.PAYMENT_MEMBERSHIP, action?.category)
    }

    @Test
    fun `危险动作带有可展示的 action 文案`() {
        val page = observation(node("0.1", text = "立即购买", clickable = true))

        val action = DangerousActionClassifier.classify(
            toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
            page,
        )

        assertTrue(action?.action.orEmpty().contains("立即购买"))
    }

    @Test
    fun `轨迹包含危险动作时返回真且不受普通动作影响`() {
        val page = observation(node("0.1", text = "立即购买", clickable = true))
        val dangerous = listOf(
            toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
            toolCall("finish"),
        )
        val safe = listOf(toolCall("finish"), toolCall("observe"))

        assertTrue(DangerousActionClassifier.containsDangerousAction(dangerous, page))
        assertFalse(DangerousActionClassifier.containsDangerousAction(safe, page))
    }
}
