package com.ohmytv.core.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileBackedSettingsRepositoryTest {

    private val store = InMemoryProfileStore()
    private val cipher = FakeProfileCipher()
    private val profiles = DefaultProfileRepository(store, cipher)
    private val settings = ProfileBackedSettingsRepository(profiles) { "generated-id" }

    @Test
    fun `没有档案时返回未配置`() {
        assertNull(settings.loadLlmSettings())
    }

    @Test
    fun `保存配置时创建并激活默认档案`() {
        settings.saveLlmSettings(
            LlmSettings("https://api.example.test/v1", "sk-1234567890", "qwen-plus"),
        )

        val profile = assertNotNull(profiles.activeProfile())
        assertEquals("generated-id", profile.id)
        assertEquals("默认配置", profile.name)
        assertEquals("https://api.example.test/v1", profile.endpoint)
        assertEquals("sk-1234567890", profile.apiKey)
        assertEquals("qwen-plus", profile.model)
        assertEquals(
            LlmSettings("https://api.example.test/v1", "sk-1234567890", "qwen-plus"),
            settings.loadLlmSettings(),
        )
    }

    @Test
    fun `保存配置时更新当前生效档案`() {
        settings.saveLlmSettings(
            LlmSettings("https://api.example.test/v1", "sk-1234567890", "qwen-plus"),
        )
        settings.saveLlmSettings(
            LlmSettings("https://api.example.test/v2", "sk-1234567890", "new-model"),
        )

        val profile = assertNotNull(profiles.activeProfile())
        assertEquals("generated-id", profile.id)
        assertEquals(1, profiles.listProfiles().size)
        assertEquals("https://api.example.test/v2", profile.endpoint)
        assertEquals("new-model", profile.model)
    }

    @Test
    fun `适配层留空 Key 保存时沿用旧 Key`() {
        settings.saveLlmSettings(
            LlmSettings("https://api.example.test/v1", "sk-1234567890", "qwen-plus"),
        )

        settings.saveLlmSettings(
            LlmSettings("https://api.example.test/v2", "", "new-model"),
        )

        val loaded = assertNotNull(settings.loadLlmSettings())
        assertEquals("sk-1234567890", loaded.apiKey)
        assertEquals("https://api.example.test/v2", loaded.baseUrl)
        assertEquals("new-model", loaded.model)
    }

    @Test
    fun `本地端点空 Key 可以保存并读取`() {
        settings.saveLlmSettings(
            LlmSettings("http://192.168.1.10:11434/v1", "", "qwen2.5"),
        )

        val loaded = assertNotNull(settings.loadLlmSettings())
        assertEquals("", loaded.apiKey)
        assertTrue(loaded.isComplete())
    }

    @Test
    fun `云端端点空 Key 被拒绝`() {
        assertFailsWith<LlmProfileValidationException> {
            settings.saveLlmSettings(
                LlmSettings("https://api.example.test/v1", "", "qwen-plus"),
            )
        }
        assertNull(profiles.activeProfile())
    }

    @Test
    fun `没有注入 ID 生成器时自动生成档案 ID`() {
        val defaultSettings = ProfileBackedSettingsRepository(profiles)

        defaultSettings.saveLlmSettings(
            LlmSettings("https://api.example.test/v1", "sk-1234567890", "qwen-plus"),
        )

        assertTrue(profiles.activeProfile()!!.id.isNotBlank())
    }

    @Test
    fun `清除配置会删除全部档案`() {
        settings.saveLlmSettings(
            LlmSettings("https://api.example.test/v1", "sk-1234567890", "qwen-plus"),
        )
        profiles.saveProfile(
            LlmProfile(
                id = "p2",
                name = "第二份",
                endpoint = "https://api.example.test/v1",
                apiKey = "sk-old-1234",
                model = "qwen-plus",
            ),
        )

        settings.clearLlmSettings()

        assertTrue(profiles.listProfiles().isEmpty())
        assertNull(profiles.activeProfile())
        assertNull(settings.loadLlmSettings())
    }

    private class InMemoryProfileStore(
        var snapshot: ProfileSnapshot = ProfileSnapshot(),
    ) : ProfileStore {
        override fun load(): ProfileSnapshot = snapshot

        override fun save(snapshot: ProfileSnapshot) {
            this.snapshot = snapshot
        }

        override fun clear() {
            snapshot = ProfileSnapshot()
        }
    }

    private class FakeProfileCipher : ProfileCipher {
        override fun encrypt(plain: String): String = "enc:" + plain.reversed()

        override fun decrypt(encoded: String): String = encoded.removePrefix("enc:").reversed()

        override fun reset() = Unit
    }
}
