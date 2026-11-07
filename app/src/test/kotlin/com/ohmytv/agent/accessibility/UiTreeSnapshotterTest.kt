package com.ohmytv.agent.accessibility

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UiTreeSnapshotterTest {

    @Test
    fun `根节点为空时返回结构化错误`() {
        val observation = UiTreeSnapshotter.snapshot(
            root = null,
            packageName = "com.example",
            timestampMs = 1L,
        )

        val error = assertNotNull(observation.error)
        assertTrue(error.contains("无法读取"))
        assertTrue(observation.nodes.isEmpty())
    }

    @Test
    fun `根节点不可见时返回结构化错误`() {
        val root = TestAccessibilityNode(isVisibleToUser = false)

        val observation = UiTreeSnapshotter.snapshot(root, "com.example", 1L)

        assertTrue(observation.error?.contains("不可见") == true)
        assertTrue(root.recycled)
    }

    @Test
    fun `按原始子节点下标生成稳定路径并跳过纯布局容器`() {
        val root = TestAccessibilityNode(
            children = listOf(
                TestAccessibilityNode(children = listOf(TestAccessibilityNode(text = "深层文本"))),
                TestAccessibilityNode(text = "同级文本"),
            ),
        )

        val observation = UiTreeSnapshotter.snapshot(root, "com.example", 1L)

        assertNull(observation.error)
        assertEquals(listOf("0.0.0", "0.1"), observation.nodes.map { it.nodeId })
        assertEquals(listOf("深层文本", "同级文本"), observation.nodes.map { it.text })
        assertTrue(root.recycled)
    }

    @Test
    fun `不可见子树被跳过但兄弟节点路径不变`() {
        val root = TestAccessibilityNode(
            children = listOf(
                TestAccessibilityNode(isVisibleToUser = false, children = listOf(TestAccessibilityNode(text = "不可见文本"))),
                TestAccessibilityNode(text = "可见文本"),
            ),
        )

        val observation = UiTreeSnapshotter.snapshot(root, "com.example", 1L)

        assertEquals(listOf("0.1"), observation.nodes.map { it.nodeId })
        assertEquals("可见文本", observation.nodes.single().text)
    }

    @Test
    fun `密码字段不输出文本和描述`() {
        val root = TestAccessibilityNode(
            children = listOf(
                TestAccessibilityNode(
                    text = "test-api-key-1234",
                    contentDescription = "API Key",
                    viewIdResourceName = "com.ohmytv.agent:id/api_key",
                    isPassword = true,
                ),
            ),
        )

        val observation = UiTreeSnapshotter.snapshot(root, "com.ohmytv.agent", 1L)

        val node = observation.nodes.single()
        assertNull(node.text)
        assertNull(node.contentDescription)
        assertEquals("com.ohmytv.agent:id/api_key", node.resourceId)
    }

    @Test
    fun `节点数量超过上限时截断并标记`() {
        val root = TestAccessibilityNode(
            children = (0 until UiTreeSnapshotter.MAX_NODES + 20).map { index ->
                TestAccessibilityNode(text = "节点 $index")
            },
        )

        val observation = UiTreeSnapshotter.snapshot(root, "com.example", 1L)

        assertEquals(UiTreeSnapshotter.MAX_NODES, observation.nodes.size)
        assertTrue(observation.truncated)
    }

    @Test
    fun `空白字段归一化为空且过长文本被截断`() {
        val longText = "长".repeat(UiTreeSnapshotter.MAX_FIELD_LENGTH + 50)
        val root = TestAccessibilityNode(
            children = listOf(
                TestAccessibilityNode(text = "   ", contentDescription = "描述", isClickable = true),
                TestAccessibilityNode(text = longText),
            ),
        )

        val observation = UiTreeSnapshotter.snapshot(root, "com.example", 1L)

        val first = observation.nodes[0]
        assertNull(first.text)
        assertEquals("描述", first.contentDescription)
        assertEquals(UiTreeSnapshotter.MAX_FIELD_LENGTH, observation.nodes[1].text?.length)
    }

    @Test
    fun `可聚焦节点即使没有文本也会出现在快照中`() {
        val root = TestAccessibilityNode(children = listOf(TestAccessibilityNode(isFocusable = true, isFocused = true)))

        val observation = UiTreeSnapshotter.snapshot(root, "com.example", 1L)

        assertEquals(1, observation.nodes.size)
        assertTrue(observation.nodes.single().focused)
    }

    @Test
    fun `节点路径只接受以零开头的十进制下标`() {
        assertEquals(listOf(0, 1, 2), NodePath.parse("0.1.2"))
        assertEquals(listOf(0), NodePath.parse("0"))
        assertNull(NodePath.parse(""))
        assertNull(NodePath.parse("1.0"))
        assertNull(NodePath.parse("0.-1"))
        assertNull(NodePath.parse("0.a"))
        assertNull(NodePath.parse("0." + "1".repeat(300)))
        assertNull(NodePath.parse("0" + ".1".repeat(30)))
    }

    @Test
    fun `按路径定位节点并回收中间节点`() {
        val target = TestAccessibilityNode(text = "目标")
        val middle = TestAccessibilityNode(children = listOf(TestAccessibilityNode(), target))
        val root = TestAccessibilityNode(children = listOf(middle))

        val found = UiNodeLocator.find(root, listOf(0, 0, 1))

        assertEquals("目标", found?.text)
        assertTrue(root.recycled)
        assertTrue(middle.recycled)
    }

    @Test
    fun `路径不存在时返回空并回收已遍历节点`() {
        val root = TestAccessibilityNode(children = listOf(TestAccessibilityNode()))

        val found = UiNodeLocator.find(root, listOf(0, 3))

        assertNull(found)
        assertTrue(root.recycled)
    }

}
