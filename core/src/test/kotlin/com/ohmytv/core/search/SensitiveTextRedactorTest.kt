package com.ohmytv.core.search

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class SensitiveTextRedactorTest {
    @Test
    fun `隐藏普通 URL`() {
        val redacted = SensitiveTextRedactor.redact("资源地址 https://example.test/a/b")
        assertEquals("资源地址 [地址已隐藏]", redacted)
    }

    @Test
    fun `隐藏 m3u8 地址`() {
        val redacted = SensitiveTextRedactor.redact("播放 https://cdn.test/live.m3u8 即可")
        assertEquals("播放 [地址已隐藏] 即可", redacted)
    }

    @Test
    fun `隐藏 token 参数`() {
        val redacted = SensitiveTextRedactor.redact("请求 token={{SECRET_abcdef12}}&quality=4k")
        assertEquals("请求 token=[已隐藏]&quality=4k", redacted)
    }

    @Test
    fun `隐藏播放地址标签`() {
        val redacted = SensitiveTextRedactor.redact("播放地址：abcd1234")
        assertEquals("[地址已隐藏]", redacted)
    }

    @Test
    fun `隐藏 tvPlayUrl 字段`() {
        val redacted = SensitiveTextRedactor.redact("tvPlayUrl=abcd1234")
        assertEquals("[地址已隐藏]", redacted)
    }

    @Test
    fun `普通文本保持不变`() {
        assertEquals("庆余年 第二季", SensitiveTextRedactor.redact("庆余年 第二季"))
        assertNull(SensitiveTextRedactor.redact(null))
        assertFalse(SensitiveTextRedactor.redact("")!!.isNotEmpty())
    }
}
