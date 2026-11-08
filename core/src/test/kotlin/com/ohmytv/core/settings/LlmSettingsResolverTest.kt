package com.ohmytv.core.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LlmSettingsResolverTest {

    private val existing = LlmSettings(
        baseUrl = "https://api.example.com/v1",
        apiKey = "saved-key",
        model = "model-a",
    )

    @Test
    fun `同一主机留空 Key 时沿用已保存的 Key`() {
        val resolved = LlmSettingsResolver.resolve(
            baseUrl = "https://api.example.com/v2",
            apiKey = "",
            model = "model-b",
            existing = existing,
        )

        assertEquals("saved-key", resolved.apiKey)
        assertNull(resolved.validationError())
    }

    @Test
    fun `更换主机且 Key 为空时拒绝并要求重新输入`() {
        val resolved = LlmSettingsResolver.resolve(
            baseUrl = "https://other.example.com/v1",
            apiKey = "",
            model = "model-a",
            existing = existing,
        )

        assertEquals("", resolved.apiKey)
        val error = assertNotNull(resolved.validationError())
        assertTrue(error.contains("重新填写 API Key"))
    }

    @Test
    fun `更换主机并重新输入 Key 时允许保存`() {
        val resolved = LlmSettingsResolver.resolve(
            baseUrl = "https://other.example.com/v1",
            apiKey = "new-key",
            model = "model-a",
            existing = existing,
        )

        assertEquals("new-key", resolved.apiKey)
        assertNull(resolved.validationError())
    }

    @Test
    fun `端口变化视为不同主机`() {
        val resolved = LlmSettingsResolver.resolve(
            baseUrl = "https://api.example.com:8443/v1",
            apiKey = "",
            model = "model-a",
            existing = existing,
        )

        assertTrue(resolved.keyHostMismatch)
    }

    @Test
    fun `切换到本地端点且 Key 为空时允许保存且不复用旧 Key`() {
        val resolved = LlmSettingsResolver.resolve(
            baseUrl = "http://192.168.1.10:11434/v1",
            apiKey = "",
            model = "qwen2.5",
            existing = existing,
        )

        assertEquals("", resolved.apiKey)
        assertFalse(resolved.keyHostMismatch)
        assertNull(resolved.validationError())
    }

    @Test
    fun `没有已保存配置时按普通校验处理`() {
        val resolved = LlmSettingsResolver.resolve(
            baseUrl = "https://api.example.com/v1",
            apiKey = "",
            model = "model-a",
            existing = null,
        )

        assertFalse(resolved.keyHostMismatch)
        assertNotNull(resolved.validationError())
    }
}
