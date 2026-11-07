package com.ohmytv.agent.settings

import com.ohmytv.core.settings.LlmSettings
import com.ohmytv.core.settings.llmConfigSummary
import com.ohmytv.testkit.InMemorySettingsRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InMemorySettingsRepositoryTest {

    @Test
    fun `保存后可以读取完整配置`() {
        val repository = InMemorySettingsRepository()
        val settings = LlmSettings("https://api.example.test/v1", "test-key-1234", "qwen-plus")

        repository.saveLlmSettings(settings)

        assertEquals(settings, repository.loadLlmSettings())
    }

    @Test
    fun `清除后返回未配置`() {
        val repository = InMemorySettingsRepository(
            LlmSettings("https://api.example.test/v1", "test-key-1234", "qwen-plus"),
        )

        repository.clearLlmSettings()

        assertNull(repository.loadLlmSettings())
        assertFalse(repository.llmConfigSummary().configured)
    }

    @Test
    fun `摘要只暴露掩码不暴露明文`() {
        val repository = InMemorySettingsRepository(
            LlmSettings("https://api.example.test/v1", "test-key-1234", "qwen-plus"),
        )

        val summary = repository.llmConfigSummary()

        assertNotNull(summary.maskedApiKey)
        assertTrue(summary.maskedApiKey!!.contains("****"))
        assertFalse(summary.toString().contains("test-key-1234"))
        assertTrue(summary.configured)
        assertTrue(summary.hasApiKey)
    }
}
