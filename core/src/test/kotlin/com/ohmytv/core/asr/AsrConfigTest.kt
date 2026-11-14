package com.ohmytv.core.asr

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AsrConfigTest {

    @Test
    fun `provider 默认为 tencent`() {
        assertEquals("tencent", AsrConfig().provider)
    }

    @Test
    fun `密钥填写状态按字段独立判断`() {
        val onlyId = AsrConfig(secretId = "id-only")
        assertTrue(onlyId.hasSecretId())
        assertFalse(onlyId.hasSecretKey())
        assertFalse(onlyId.isConfigured())

        val complete = AsrConfig(secretId = "id", secretKey = "key")
        assertTrue(complete.hasSecretId())
        assertTrue(complete.hasSecretKey())
        assertTrue(complete.isConfigured())
    }

    @Test
    fun `掩码保留前缀与后四位`() {
        val config = AsrConfig(secretId = "AKID1234567890abcd", secretKey = "secret-1234567890xyz")

        assertEquals("AKI****abcd", config.maskedSecretId())
        assertEquals("sec****0xyz", config.maskedSecretKey())
    }

    @Test
    fun `短密钥掩码不保留原文`() {
        val config = AsrConfig(secretId = "abc", secretKey = "abcdefgh")

        assertEquals("****", config.maskedSecretId())
        assertEquals("ab****", config.maskedSecretKey())
    }

    @Test
    fun `toString 不包含明文密钥`() {
        val config = AsrConfig(secretId = "plain-id", secretKey = "plain-key")

        val text = config.toString()

        assertFalse(text.contains("plain-id"))
        assertFalse(text.contains("plain-key"))
        assertTrue(text.contains("****"))
    }

    @Test
    fun `空 provider 归一化为默认腾讯云`() {
        assertEquals("tencent", AsrSettingsValidator.normalizeProvider("   "))
        assertEquals("tencent", AsrSettingsValidator.normalizeProvider("tencent"))
    }

    @Test
    fun `合法配置通过校验`() {
        assertNull(AsrSettingsValidator.validate("", "id", "key"))
        assertNull(AsrSettingsValidator.validate("tencent", "", ""))
    }

    @Test
    fun `provider 过长或包含控制字符时被拒绝`() {
        assertNotNull(AsrSettingsValidator.validate("x".repeat(65), "", ""))
        assertNotNull(AsrSettingsValidator.validate("ten\u0000cent", "", ""))
    }

    @Test
    fun `密钥过长或包含控制字符时被拒绝`() {
        assertNotNull(AsrSettingsValidator.validate("tencent", "i".repeat(1_025), ""))
        assertNotNull(AsrSettingsValidator.validate("tencent", "", "k".repeat(4_097)))
        assertNotNull(AsrSettingsValidator.validate("tencent", "id", "key\u0001"))
    }
}
