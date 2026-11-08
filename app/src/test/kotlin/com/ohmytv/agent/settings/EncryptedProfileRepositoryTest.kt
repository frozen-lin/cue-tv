package com.ohmytv.agent.settings

import com.ohmytv.core.settings.LlmProfile
import com.ohmytv.core.settings.ProfileCipher
import com.ohmytv.core.settings.ProfileSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EncryptedProfileRepositoryTest {

    private val settingsStore = SharedPreferencesProfileStoreTest.InMemorySettingsStore()
    private val store = SharedPreferencesProfileStore(settingsStore)
    private val cipher = FakeProfileCipher()
    private val repository = EncryptedProfileRepository(store, cipher)

    @Test
    fun `保存档案后 Key 以密文落盘且不出现明文`() {
        repository.saveProfile(profile(apiKey = "sk-1234567890"))

        val raw = assertNotNull(settingsStore.getString(SharedPreferencesProfileStore.KEY_PROFILES))
        assertFalse(raw.contains("sk-1234567890"))
        assertTrue(raw.contains("enc:"))
        assertEquals("sk-1234567890", repository.activeProfile()?.apiKey)
    }

    @Test
    fun `每份档案的 Key 独立加密`() {
        repository.saveProfile(profile(id = "p1", apiKey = "key-one-1111"))
        repository.saveProfile(profile(id = "p2", apiKey = "key-two-2222"))

        val raw = assertNotNull(settingsStore.getString(SharedPreferencesProfileStore.KEY_PROFILES))
        assertFalse(raw.contains("key-one-1111"))
        assertFalse(raw.contains("key-two-2222"))
        val encrypted = store.load().profiles.map { it.encryptedApiKey }
        assertEquals(2, encrypted.distinct().size)
    }

    @Test
    fun `构造时清理旧版单份配置键`() {
        settingsStore.update(
            put = mapOf(
                "llm_base_url" to "https://old.example.test/v1",
                "llm_model" to "old-model",
                "llm_api_key_encrypted" to "enc:old",
                "llm_api_key" to "old-plain-key",
            ),
            remove = emptySet(),
        )

        EncryptedProfileRepository(store, cipher)

        assertNull(settingsStore.getString("llm_base_url"))
        assertNull(settingsStore.getString("llm_model"))
        assertNull(settingsStore.getString("llm_api_key_encrypted"))
        assertNull(settingsStore.getString("llm_api_key"))
    }

    @Test
    fun `本地端点空 Key 不写入密文`() {
        repository.saveProfile(
            profile(endpoint = "http://192.168.1.10:11434/v1", apiKey = "", model = "qwen2.5"),
        )

        val snapshot = store.load()
        assertEquals("", snapshot.profiles.single().encryptedApiKey)
        assertEquals("", repository.activeProfile()?.apiKey)
    }

    @Test
    fun `解密失败时清除密文并重置密钥`() {
        repository.saveProfile(profile(id = "p1"))
        repository.saveProfile(profile(id = "p2"))
        cipher.failDecrypt = true

        val profiles = repository.listProfiles()

        assertTrue(profiles.all { it.apiKey.isEmpty() })
        assertEquals(1, cipher.resetCount)
        assertTrue(store.load().profiles.all { it.encryptedApiKey.isEmpty() })
    }

    @Test
    fun `摘要不包含明文 Key`() {
        repository.saveProfile(profile(apiKey = "sk-1234567890"))

        val summary = repository.listSummaries().single()

        assertFalse(summary.toString().contains("sk-1234567890"))
        assertNotNull(summary.maskedApiKey)
        assertTrue(summary.configured)
    }

    private fun profile(
        id: String = "p1",
        endpoint: String = "https://api.example.test/v1",
        apiKey: String = "sk-1234567890",
        model: String = "qwen-plus",
    ): LlmProfile = LlmProfile(
        id = id,
        name = "档案$id",
        providerId = null,
        endpoint = endpoint,
        apiKey = apiKey,
        model = model,
    )

    private class FakeProfileCipher : ProfileCipher {
        var failDecrypt: Boolean = false
        var resetCount: Int = 0

        override fun encrypt(plain: String): String = "enc:" + plain.reversed()

        override fun decrypt(encoded: String): String {
            if (failDecrypt) {
                error("decrypt failed")
            }
            return encoded.removePrefix("enc:").reversed()
        }

        override fun reset() {
            resetCount += 1
        }
    }
}
