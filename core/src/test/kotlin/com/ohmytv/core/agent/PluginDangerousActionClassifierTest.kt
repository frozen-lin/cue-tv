package com.ohmytv.core.agent

import com.ohmytv.core.apps.tvbox.TvBoxPlugin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 插件语义分类测试。
 *
 * 通用层只提供匹配引擎与安全关键逻辑；词表由插件声明，
 * 未注入语义时插件领域词不参与分类。
 */
class PluginDangerousActionClassifierTest {

    private val semantics = TvBoxPlugin().dangerousSemantics

    @Test
    fun `插件危险工具名关键字命中分类`() {
        val action = DangerousActionClassifier.classify(
            toolCall("vip_activation"),
            null,
            semantics,
        )

        assertEquals(DangerousActionCategory.PAYMENT_MEMBERSHIP, action?.category)
    }

    @Test
    fun `未注入插件语义时插件领域工具名不命中`() {
        val action = DangerousActionClassifier.classify(toolCall("vip_activation"))

        assertNull(action)
    }

    @Test
    fun `插件强动作短语命中分类`() {
        val page = observation(node("0.1", text = "扫码开通专属权益", clickable = true))

        val action = DangerousActionClassifier.classify(
            toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
            page,
            semantics,
        )

        assertEquals(DangerousActionCategory.PAYMENT_MEMBERSHIP, action?.category)
    }

    @Test
    fun `插件精确标签命中分类`() {
        val page = observation(node("0.1", text = "开通", clickable = true))

        val action = DangerousActionClassifier.classify(
            toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
            page,
            semantics,
        )

        assertEquals(DangerousActionCategory.PAYMENT_MEMBERSHIP, action?.category)
    }

    @Test
    fun `插件语义不改变通用分类优先级`() {
        val page = observation(node("0.1", text = "注销账号", clickable = true))

        val action = DangerousActionClassifier.classify(
            toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
            page,
            semantics,
        )

        assertEquals(DangerousActionCategory.ACCOUNT_SECURITY, action?.category)
    }

    @Test
    fun `任意插件声明的语义都可参与分类`() {
        val custom = listOf(
            DangerousActionSemantics(
                category = DangerousActionCategory.DELETE_CONTENT,
                toolNameKeywords = listOf("wipe"),
                exactLabels = setOf("清空缓存"),
            ),
        )

        assertEquals(
            DangerousActionCategory.DELETE_CONTENT,
            DangerousActionClassifier.classify(toolCall("wipe_data"), null, custom)?.category,
        )
        assertEquals(
            DangerousActionCategory.DELETE_CONTENT,
            DangerousActionClassifier.classify(
                toolCall("tap", arguments("nodeId" to stringArg("0.1"))),
                observation(node("0.1", text = "清空缓存", clickable = true)),
                custom,
            )?.category,
        )
    }

    @Test
    fun `containsDangerousAction 接受插件语义`() {
        val page = observation(node("0.1", text = "扫码开通专属权益", clickable = true))
        val actions = listOf(toolCall("tap", arguments("nodeId" to stringArg("0.1"))))

        assertTrue(DangerousActionClassifier.containsDangerousAction(actions, page, semantics))
        assertFalse(DangerousActionClassifier.containsDangerousAction(actions, page))
    }
}
