package com.ohmytv.core.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LlmSettingsTest {

    @Test
    fun `三项齐全时配置完整`() {
        val settings = LlmSettings("https://api.example.test/v1", "sk-1234567890", "qwen-plus")

        assertTrue(settings.isComplete())
    }

    @Test
    fun `缺少任意一项时配置不完整`() {
        assertFalse(LlmSettings("", "sk-1234567890", "qwen-plus").isComplete())
        assertFalse(LlmSettings("https://api.example.test/v1", " ", "qwen-plus").isComplete())
        assertFalse(LlmSettings("https://api.example.test/v1", "sk-1234567890", "").isComplete())
    }

    @Test
    fun `API Key 掩码保留前缀和后四位`() {
        assertEquals("sk-****1234", LlmSettings.maskApiKey("sk-abcdefgh1234"))
        assertEquals("sk-****1234", LlmSettings("http://x", "sk-abcdefgh1234", "m").maskedApiKey())
    }

    @Test
    fun `短 Key 和空 Key 不会泄露字符`() {
        assertEquals("", LlmSettings.maskApiKey(""))
        assertEquals("****", LlmSettings.maskApiKey("abcd"))
        assertEquals("ab****", LlmSettings.maskApiKey("abcdefgh"))
    }

    @Test
    fun `配置摘要只暴露掩码`() {
        val repository = object : SettingsRepository {
            override fun loadLlmSettings(): LlmSettings =
                LlmSettings("https://api.example.test/v1", "sk-secret-value-9999", "gpt-4o-mini")

            override fun saveLlmSettings(settings: LlmSettings) = Unit

            override fun clearLlmSettings() = Unit
        }

        val summary = repository.llmConfigSummary()

        assertEquals("https://api.example.test/v1", summary.baseUrl)
        assertEquals("gpt-4o-mini", summary.model)
        assertEquals("sk-****9999", summary.maskedApiKey)
        assertTrue(summary.hasApiKey)
        assertTrue(summary.configured)
        assertFalse(summary.toString().contains("secret-value"))
    }

    @Test
    fun `toString 不包含明文 Key`() {
        val text = LlmSettings("https://api.example.test/v1", "testkey-1234", "m").toString()

        assertFalse(text.contains("testkey-1234"))
        assertTrue(text.contains("****"))
    }

    @Test
    fun `统一校验拒绝空值和非法 URL`() {
        assertTrue(LlmSettingsValidator.validate("", "key-1234", "m")!!.contains("base_url"))
        assertTrue(LlmSettingsValidator.validate("https://", "key-1234", "m")!!.contains("http"))
        assertTrue(LlmSettingsValidator.validate("https://api.example.test", "", "m")!!.contains("API Key"))
        assertTrue(LlmSettingsValidator.validate("https://api.example.test", "key-1234", " ")!!.contains("模型"))
        assertEquals(
            null,
            LlmSettingsValidator.validate("https://api.example.test/v1", "key-1234", "qwen-plus"),
        )
    }

    @Test
    fun `公网 HTTP 地址被拒绝但局域网 HTTP 允许`() {
        assertTrue(
            LlmSettingsValidator.validate("http://api.example.test/v1", "key-1234", "m")!!
                .contains("https"),
        )
        assertEquals(
            null,
            LlmSettingsValidator.validate("http://192.168.1.5:8000/v1", "key-1234", "m"),
        )
        assertEquals(
            null,
            LlmSettingsValidator.validate("http://127.0.0.1:8000/v1", "key-1234", "m"),
        )
    }

    @Test
    fun `base_url 不允许用户信息和查询参数`() {
        assertTrue(
            LlmSettingsValidator.validate(
                "https://user:pass@api.example.test/v1",
                "key-1234",
                "m",
            )!!.contains("用户信息"),
        )
        assertTrue(
            LlmSettingsValidator.validate(
                "https://api.example.test/v1?token=abc",
                "key-1234",
                "m",
            )!!.contains("查询参数"),
        )
    }

    @Test
    fun `空仓库返回未配置摘要`() {
        val summary = (null as SettingsRepository?).llmConfigSummary()

        assertNull(summary.baseUrl)
        assertNull(summary.model)
        assertNull(summary.maskedApiKey)
        assertFalse(summary.hasApiKey)
        assertFalse(summary.configured)
    }
}
