package com.ohmytv.core.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LlmProfileTest {

    @Test
    fun `云端端点必须填写 Key 才完整`() {
        val profile = LlmProfile(
            id = "p1",
            name = "公司 Key",
            endpoint = "https://api.example.test/v1",
            apiKey = "sk-1234567890",
            model = "qwen-plus",
        )

        assertTrue(profile.isComplete())
        assertFalse(profile.copy(apiKey = "").isComplete())
    }

    @Test
    fun `本地端点允许空 Key`() {
        val profile = LlmProfile(
            id = "local",
            name = "家里 Ollama",
            endpoint = "http://192.168.1.10:11434/v1",
            apiKey = "",
            model = "qwen2.5",
        )

        assertTrue(profile.isComplete())
    }

    @Test
    fun `toString 与摘要不包含明文 Key`() {
        val key = "sk-secret-value-9999"
        val profile = LlmProfile(
            id = "p1",
            name = "档案",
            endpoint = "https://api.example.test/v1",
            apiKey = key,
            model = "qwen-plus",
        )

        assertFalse(profile.toString().contains(key))
        assertTrue(profile.toString().contains("****"))

        val summary = profile.toSummary(isActive = true)
        assertFalse(summary.toString().contains(key))
        assertEquals("sk-****9999", summary.maskedApiKey)
        assertTrue(summary.hasApiKey)
        assertTrue(summary.active)
        assertTrue(summary.configured)
    }

    @Test
    fun `本地端点摘要没有掩码但有配置`() {
        val profile = LlmProfile(
            id = "local",
            name = "本地",
            endpoint = "http://127.0.0.1:1234/v1",
            apiKey = "",
            model = "local-model",
        )

        val summary = profile.toSummary(isActive = false)

        assertNull(summary.maskedApiKey)
        assertFalse(summary.hasApiKey)
        assertTrue(summary.configured)
        assertFalse(summary.active)
    }

    @Test
    fun `转换为运行时值对象`() {
        val profile = LlmProfile(
            id = "p1",
            name = "档案",
            endpoint = "https://api.example.test/v1",
            apiKey = "sk-1234567890",
            model = "qwen-plus",
        )

        assertEquals(
            LlmSettings("https://api.example.test/v1", "sk-1234567890", "qwen-plus"),
            profile.toLlmSettings(),
        )
    }

    @Test
    fun `端点 authority 比较 scheme host 和端口`() {
        assertTrue(
            LlmEndpoint.sameAuthority(
                "https://api.example.test/v1",
                "https://API.example.test:443/v2",
            ),
        )
        assertFalse(
            LlmEndpoint.sameAuthority(
                "https://api.example.test/v1",
                "https://api.example.test:8443/v1",
            ),
        )
        assertFalse(
            LlmEndpoint.sameAuthority(
                "http://api.example.test/v1",
                "https://api.example.test/v1",
            ),
        )
        assertTrue(
            LlmEndpoint.sameAuthority(
                "http://192.168.1.10:8000/v1",
                "http://192.168.1.10:8000/v2",
            ),
        )
        assertFalse(
            LlmEndpoint.sameAuthority("https://api.example.test/v1", "not-a-url"),
        )
    }

    @Test
    fun `识别局域网与回环地址`() {
        assertTrue(LlmEndpoint.isLocal("http://localhost:8000/v1"))
        assertTrue(LlmEndpoint.isLocal("http://127.0.0.1:8000/v1"))
        assertTrue(LlmEndpoint.isLocal("http://10.0.0.5:8000/v1"))
        assertTrue(LlmEndpoint.isLocal("http://172.16.8.9:8000/v1"))
        assertTrue(LlmEndpoint.isLocal("http://192.168.1.20:8000/v1"))
        assertTrue(LlmEndpoint.isLocal("http://[::1]:8000/v1"))
        assertTrue(LlmEndpoint.isLocal("http://ollama.local:11434/v1"))
        assertFalse(LlmEndpoint.isLocal("https://api.example.test/v1"))
        assertFalse(LlmEndpoint.isLocal("https://172.32.0.1/v1"))
        assertFalse(LlmEndpoint.isLocal("not-a-url"))
        assertFalse(LlmEndpoint.isLocalHost(""))
        assertFalse(LlmEndpoint.isLocalHost("192.168.1.999"))
        assertTrue(LlmEndpoint.isLocalHost("[fe80::1]"))
        assertTrue(LlmEndpoint.isLocal("http://[fe80::1]:8000/v1"))
    }

    @Test
    fun `非法 scheme 和越界端口不产生 authority`() {
        assertNull(LlmEndpoint.authority("ftp://api.example.test/v1"))
        assertNull(LlmEndpoint.authority("https://api.example.test:70000/v1"))
        assertNull(LlmEndpoint.authority("not-a-url"))
        assertEquals(
            EndpointAuthority("http", "api.example.test", 80),
            LlmEndpoint.authority("http://api.example.test/v1"),
        )
    }

    @Test
    fun `统一校验允许本地空 Key 但拒绝云端空 Key`() {
        assertNull(
            LlmSettingsValidator.validate("http://192.168.1.10:11434/v1", "", "qwen2.5"),
        )
        assertNull(
            LlmSettingsValidator.validate("http://ollama.local:11434/v1", "", "qwen2.5"),
        )
        assertTrue(
            LlmSettingsValidator.validate("https://api.example.test/v1", "", "qwen-plus")!!
                .contains("API Key"),
        )
    }

    @Test
    fun `本地 HTTP 端点允许使用 local 主机名`() {
        assertNull(
            LlmSettingsValidator.validateEndpoint("http://ollama.local:11434/v1"),
        )
        assertTrue(
            LlmSettingsValidator.validateEndpoint("http://api.example.test/v1")!!
                .contains("https"),
        )
    }
}
