package com.ohmytv.core.device

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SensitiveTextRedactorTest {

    private val fieldRegistry = SensitiveFieldRegistry(
        resourceIdPatterns = listOf(Regex("(?i)tvPlayUrl")),
        bareFieldPatterns = listOf(Regex("(?i)tvPlayUrl\\s*[=:：]?\\s*\\S*")),
    )

    @BeforeTest
    fun installFieldRegistry() {
        SensitiveTextRedactor.installFieldRegistry(fieldRegistry)
    }

    @AfterTest
    fun resetFieldRegistry() {
        SensitiveTextRedactor.installFieldRegistry(SensitiveFieldRegistry.EMPTY)
    }

    @Test
    fun `空文本归一化为空`() {
        assertNull(SensitiveTextRedactor.redact(null))
        assertNull(SensitiveTextRedactor.redact("   "))
    }

    @Test
    fun `普通文本保持不变`() {
        assertEquals("搜索 庆余年", SensitiveTextRedactor.redact("搜索 庆余年"))
    }

    @Test
    fun `URL 和 m3u8 地址被隐藏`() {
        val url = SensitiveTextRedactor.redact("播放地址 http://10.0.0.2:9978/live.m3u8?token=abc")
        val m3u8 = SensitiveTextRedactor.redact("http://cdn.example.com/a.m3u8")

        assertFalse(url!!.contains("10.0.0.2"))
        assertFalse(url.contains("token=abc"))
        assertTrue(url.contains(SensitiveTextRedactor.MASK))
        assertFalse(m3u8!!.contains("cdn.example.com"))
    }

    @Test
    fun `不带协议头的 m3u8 文件名也被隐藏`() {
        val masked = SensitiveTextRedactor.redact("index.m3u8?sign=abc")

        assertFalse(masked!!.contains("m3u8"))
        assertFalse(masked.contains("sign=abc"))
        assertTrue(masked.contains(SensitiveTextRedactor.MASK))
    }

    @Test
    fun `token 等凭证键值被隐藏`() {
        val masked = SensitiveTextRedactor.redact("access_token=abc123")
        val password = SensitiveTextRedactor.redact("password: hunter2")

        assertFalse(masked!!.contains("abc123"))
        assertTrue(masked.contains(SensitiveTextRedactor.MASK))
        assertFalse(password!!.contains("hunter2"))
    }

    @Test
    fun `裸 API Key 被隐藏`() {
        val masked = SensitiveTextRedactor.redact("key sk-abcdefgh12345678")

        assertFalse(masked!!.contains("abcdefgh"))
        assertTrue(masked.contains(SensitiveTextRedactor.MASK))
    }

    @Test
    fun `独立 API Key 和 Bearer 令牌被隐藏`() {
        val apiKey = SensitiveTextRedactor.redact("sk-" + "abcdefghijklmnop")
        val bearer = SensitiveTextRedactor.redact("Authorization: Bearer " + "abc.def.ghi")

        assertFalse(apiKey!!.contains("abcdefghijklmnop"))
        assertFalse(bearer!!.contains("abc.def.ghi"))
        assertTrue(apiKey.contains(SensitiveTextRedactor.MASK))
    }

    @Test
    fun `JWT 令牌被隐藏`() {
        val jwt = "eyJ" + "hbGciOiJIUzI1NiJ9" +
            ".eyJzdWIiOiIxMjM0NTY3ODkwIn0" +
            ".signaturepart"

        val masked = SensitiveTextRedactor.redact("凭证 $jwt")

        assertFalse(masked!!.contains("hbGciOiJIUzI1NiJ9"))
        assertTrue(masked.contains(SensitiveTextRedactor.MASK))
    }

    @Test
    fun `配对令牌和会话令牌被隐藏`() {
        val pairing = SensitiveTextRedactor.redact(
            "配对令牌: " + "PAIRINGTOKENVALUE",
        )
        val session = SensitiveTextRedactor.redact(
            "session_token=" + "SESSIONTOKENVALUE",
        )

        assertFalse(pairing!!.contains("PAIRINGTOKENVALUE"))
        assertFalse(session!!.contains("SESSIONTOKENVALUE"))
        assertTrue(pairing.contains(SensitiveTextRedactor.MASK))
        assertTrue(session.contains(SensitiveTextRedactor.MASK))
    }

    @Test
    fun `裸字段只在注入插件模式后隐藏`() {
        SensitiveTextRedactor.installFieldRegistry(SensitiveFieldRegistry.EMPTY)
        assertEquals("tvPlayUrl=secret-value", SensitiveTextRedactor.redact("tvPlayUrl=secret-value"))

        SensitiveTextRedactor.installFieldRegistry(fieldRegistry)
        val masked = SensitiveTextRedactor.redact("tvPlayUrl=secret-value")
        assertFalse(masked!!.contains("tvPlayUrl"))
        assertFalse(masked.contains("secret-value"))
    }

    @Test
    fun `裸 tvPlayUrl 字段被隐藏`() {
        val masked = SensitiveTextRedactor.redact(
            "tvPlayUrl=" + "http://example.test/secret",
        )

        assertFalse(masked!!.contains("tvPlayUrl"))
        assertFalse(masked.contains("example.test"))
    }

    @Test
    fun `播放地址标签和 tvPlayUrl 节点整段隐藏`() {
        assertEquals(
            SensitiveTextRedactor.MASK,
            SensitiveTextRedactor.redact("播放地址：abc"),
        )
        assertEquals(
            SensitiveTextRedactor.MASK,
            SensitiveTextRedactor.redactNodeText(
                text = "magnet:?xt=urn:btih:0123",
                resourceId = "com.huawei.himovceie:id/tvPlayUrl",
            ),
        )
    }
}
