package com.ohmytv.core.device

import com.ohmytv.core.apps.tvbox.TvBoxPlugin
import com.ohmytv.protocol.DeviceLimits
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UiAutomatorDumpParserTest {

    @BeforeTest
    fun installPluginSensitiveFields() {
        SensitiveTextRedactor.installFieldRegistry(
            SensitiveFieldRegistry.of(TvBoxPlugin().sensitiveFields),
        )
    }

    @AfterTest
    fun resetSensitiveFields() {
        SensitiveTextRedactor.installFieldRegistry(SensitiveFieldRegistry.EMPTY)
    }

    @Test
    fun `解析节点路径 bounds 与交互属性`() {
        val observation = UiAutomatorDumpParser.parse(sampleXml().toByteArray(), timestampMs = 42L)

        assertNull(observation.error)
        assertEquals("com.test", observation.packageName)
        assertEquals(42L, observation.timestampMs)
        assertEquals(listOf("0.0", "0.1"), observation.nodes.map { it.nodeId })
        val search = observation.nodes[0]
        assertEquals("搜索", search.text)
        assertEquals("com.test:id/search", search.resourceId)
        assertEquals(Bounds(10, 20, 200, 80), search.bounds)
        assertTrue(search.clickable)
        assertTrue(search.focused)
    }

    @Test
    fun `密码节点不保留文本`() {
        val observation = UiAutomatorDumpParser.parse(sampleXml().toByteArray())

        val password = observation.nodes.single { it.resourceId == "com.test:id/pwd" }
        assertNull(password.text)
        assertNull(password.contentDescription)
    }

    @Test
    fun `播放地址和 URL 文本被脱敏`() {
        val xml = hierarchy(
            node(
                text = "http://10.0.0.2:9978/live.m3u8?token=abc",
                resourceId = "com.test:id/url",
                bounds = "[0,0][100,50]",
            ),
            node(
                text = "magnet:?xt=urn:btih:0123",
                resourceId = "com.huawei.himovceie:id/tvPlayUrl",
                bounds = "[0,60][100,110]",
            ),
        )

        val observation = UiAutomatorDumpParser.parse(xml.toByteArray())

        val texts = observation.nodes.mapNotNull { it.text }
        assertTrue(texts.isNotEmpty())
        texts.forEach { text ->
            assertFalse(text.contains("10.0.0.2"))
            assertFalse(text.contains("token=abc"))
            assertFalse(text.contains("magnet:"))
        }
        assertTrue(texts.contains(SensitiveTextRedactor.MASK))
    }

    @Test
    fun `畸形 XML 返回结构化错误`() {
        val observation = UiAutomatorDumpParser.parse("<hierarchy><node text='x'>".toByteArray())

        val error = assertNotNull(observation.error)
        assertTrue(error.contains("解析"))
        assertTrue(observation.nodes.isEmpty())
    }

    @Test
    fun `DOCTYPE 外部实体被拒绝`() {
        val xxe = """
            <?xml version="1.0"?>
            <!DOCTYPE hierarchy [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <hierarchy><node text="&xxe;" bounds="[0,0][1,1]"/></hierarchy>
        """.trimIndent()

        val observation = UiAutomatorDumpParser.parse(xxe.toByteArray())

        assertNotNull(observation.error)
        assertTrue(observation.nodes.isEmpty())
    }

    @Test
    fun `超过大小上限的 XML 被拒绝`() {
        val oversized = ByteArray(UiAutomatorDumpParser.MAX_XML_BYTES + 1)

        val observation = UiAutomatorDumpParser.parse(oversized)

        val error = assertNotNull(observation.error)
        assertTrue(error.contains("过大"))
    }

    @Test
    fun `空 XML 返回结构化错误`() {
        val observation = UiAutomatorDumpParser.parse(ByteArray(0))

        assertNotNull(observation.error)
    }

    @Test
    fun `节点过多时截断并标记`() {
        val children = (0 until 450).joinToString("\n") { index ->
            node(text = "节点 $index", bounds = "[0,0][10,10]")
        }
        val xml = "<hierarchy><node bounds=\"[0,0][100,100]\">$children</node></hierarchy>"

        val observation = UiAutomatorDumpParser.parse(xml.toByteArray())

        assertEquals(DeviceLimits.MAX_OBSERVATION_NODES, observation.nodes.size)
        assertTrue(observation.truncated)
    }

    @Test
    fun `超长文本被截断到限制长度`() {
        val longText = "长".repeat(400)
        val xml = hierarchy(
            node(text = longText, bounds = "[0,0][10,10]"),
        )

        val observation = UiAutomatorDumpParser.parse(xml.toByteArray())

        assertEquals(
            DeviceLimits.MAX_EXPECTED_FIELD_LENGTH,
            observation.nodes.single().text?.length,
        )
    }

    @Test
    fun `非法 bounds 归一化为零区域`() {
        val xml = hierarchy(
            node(text = "坏区域", bounds = "not-a-bounds"),
        )

        val observation = UiAutomatorDumpParser.parse(xml.toByteArray())

        assertEquals(Bounds(0, 0, 0, 0), observation.nodes.single().bounds)
    }

    private fun sampleXml(): String = hierarchy(
        node(
            text = "搜索",
            resourceId = "com.test:id/search",
            bounds = "[10,20][200,80]",
            clickable = true,
            focused = true,
        ),
        node(
            text = "密码123",
            resourceId = "com.test:id/pwd",
            bounds = "[0,100][200,200]",
            password = true,
        ),
    )

    private fun hierarchy(vararg nodes: String): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\" ?>\n")
        append("<hierarchy rotation=\"0\">\n")
        append(
            "  <node index=\"0\" text=\"\" resource-id=\"\" class=\"android.widget.FrameLayout\" " +
                "package=\"com.test\" content-desc=\"\" clickable=\"false\" focusable=\"false\" " +
                "focused=\"false\" password=\"false\" bounds=\"[0,0][1920,1080]\">\n",
        )
        nodes.forEach { append("    ").append(it).append('\n') }
        append("  </node>\n")
        append("</hierarchy>")
    }

    private fun node(
        text: String,
        resourceId: String = "",
        contentDescription: String = "",
        bounds: String,
        clickable: Boolean = false,
        focusable: Boolean = false,
        focused: Boolean = false,
        password: Boolean = false,
    ): String =
        "<node index=\"0\" text=\"$text\" resource-id=\"$resourceId\" " +
            "class=\"android.widget.TextView\" package=\"com.test\" " +
            "content-desc=\"$contentDescription\" clickable=\"$clickable\" " +
            "focusable=\"$focusable\" focused=\"$focused\" password=\"$password\" " +
            "bounds=\"$bounds\" />"
}
