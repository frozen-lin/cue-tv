package com.ohmytv.agent.settings

import com.ohmytv.core.settings.LlmSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EncryptedSettingsRepositoryTest {

    private val store = InMemorySettingsStore()
    private val cipher = FakeSettingsCipher()
    private val repository = EncryptedSettingsRepository(store, cipher)

    @Test
    fun `保存后 Key 以密文落盘且可以读取`() {
        val settings = LlmSettings("https://api.example.test/v1", "test-key-1234", "qwen-plus")

        repository.saveLlmSettings(settings)

        assertEquals(settings, repository.loadLlmSettings())
        assertNull(store.getString(EncryptedSettingsRepository.KEY_API_KEY_LEGACY_PLAIN))
        val encrypted = assertNotNull(
            store.getString(EncryptedSettingsRepository.KEY_API_KEY_ENCRYPTED),
        )
        assertFalse(encrypted.contains("test-key-1234"))
        assertTrue(encrypted.startsWith("enc:"))
    }

    @Test
    fun `旧明文 Key 在读取时迁移为密文`() {
        store.update(
            put = mapOf(
                EncryptedSettingsRepository.KEY_BASE_URL to "https://api.example.test/v1",
                EncryptedSettingsRepository.KEY_MODEL to "qwen-plus",
                EncryptedSettingsRepository.KEY_API_KEY_LEGACY_PLAIN to "legacy-key-9999",
            ),
            remove = emptySet(),
        )

        val settings = assertNotNull(repository.loadLlmSettings())

        assertEquals("legacy-key-9999", settings.apiKey)
        assertNull(store.getString(EncryptedSettingsRepository.KEY_API_KEY_LEGACY_PLAIN))
        assertNotNull(store.getString(EncryptedSettingsRepository.KEY_API_KEY_ENCRYPTED))
    }

    @Test
    fun `迁移加密失败时删除明文而不是保留`() {
        cipher.failEncrypt = true
        store.update(
            put = mapOf(
                EncryptedSettingsRepository.KEY_BASE_URL to "https://api.example.test/v1",
                EncryptedSettingsRepository.KEY_MODEL to "qwen-plus",
                EncryptedSettingsRepository.KEY_API_KEY_LEGACY_PLAIN to "legacy-key-9999",
            ),
            remove = emptySet(),
        )

        val settings = repository.loadLlmSettings()

        assertNull(settings)
        assertNull(store.getString(EncryptedSettingsRepository.KEY_API_KEY_LEGACY_PLAIN))
        assertNull(store.getString(EncryptedSettingsRepository.KEY_API_KEY_ENCRYPTED))
    }

    @Test
    fun `解密失败时清除密文并重置密钥`() {
        cipher.failDecrypt = true
        store.update(
            put = mapOf(
                EncryptedSettingsRepository.KEY_BASE_URL to "https://api.example.test/v1",
                EncryptedSettingsRepository.KEY_MODEL to "qwen-plus",
                EncryptedSettingsRepository.KEY_API_KEY_ENCRYPTED to "enc:broken",
            ),
            remove = emptySet(),
        )

        val settings = repository.loadLlmSettings()

        assertNull(settings)
        assertTrue(cipher.resetCalled)
        assertNull(store.getString(EncryptedSettingsRepository.KEY_API_KEY_ENCRYPTED))
    }

    @Test
    fun `清除配置后返回未配置`() {
        repository.saveLlmSettings(
            LlmSettings("https://api.example.test/v1", "test-key-1234", "qwen-plus"),
        )

        repository.clearLlmSettings()

        assertNull(repository.loadLlmSettings())
        assertTrue(store.values.isEmpty())
    }

    @Test
    fun `配置不完整时返回 null`() {
        store.update(
            put = mapOf(
                EncryptedSettingsRepository.KEY_BASE_URL to "https://api.example.test/v1",
                EncryptedSettingsRepository.KEY_MODEL to "",
            ),
            remove = emptySet(),
        )

        assertNull(repository.loadLlmSettings())
    }

    private class InMemorySettingsStore : SettingsStore {
        val values = mutableMapOf<String, String>()

        override fun getString(key: String): String? = values[key]

        override fun update(put: Map<String, String>, remove: Set<String>) {
            values.putAll(put)
            remove.forEach { values.remove(it) }
        }

        override fun clear() {
            values.clear()
        }
    }

    private class FakeSettingsCipher : SettingsCipher {
        var failEncrypt: Boolean = false
        var failDecrypt: Boolean = false
        var resetCalled: Boolean = false

        override fun encrypt(plain: String): String {
            if (failEncrypt) {
                error("encrypt failed")
            }
            return "enc:" + plain.reversed()
        }

        override fun decrypt(encoded: String): String {
            if (failDecrypt) {
                error("decrypt failed")
            }
            return encoded.removePrefix("enc:").reversed()
        }

        override fun reset() {
            resetCalled = true
        }
    }
}
