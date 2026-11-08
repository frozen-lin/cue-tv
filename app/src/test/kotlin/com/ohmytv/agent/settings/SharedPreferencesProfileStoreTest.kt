package com.ohmytv.agent.settings

import com.ohmytv.core.settings.ProfileSnapshot
import com.ohmytv.core.settings.StoredLlmProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SharedPreferencesProfileStoreTest {

    private val settingsStore = InMemorySettingsStore()
    private val store = SharedPreferencesProfileStore(settingsStore)

    @Test
    fun `保存后可以读取档案快照`() {
        val snapshot = ProfileSnapshot(
            profiles = listOf(
                StoredLlmProfile(
                    id = "p1",
                    name = "公司 Key",
                    providerId = "deepseek",
                    endpoint = "https://api.deepseek.com",
                    encryptedApiKey = "enc:abc",
                    model = "deepseek-chat",
                ),
            ),
            activeProfileId = "p1",
        )

        store.save(snapshot)

        assertEquals(snapshot, store.load())
        assertTrue(settingsStore.values.containsKey(SharedPreferencesProfileStore.KEY_PROFILES))
    }

    @Test
    fun `空存储返回空快照`() {
        assertEquals(ProfileSnapshot(), store.load())
    }

    @Test
    fun `损坏的 JSON 返回空快照并保留备份`() {
        settingsStore.update(
            put = mapOf(SharedPreferencesProfileStore.KEY_PROFILES to "{not-json"),
            remove = emptySet(),
        )

        assertEquals(ProfileSnapshot(), store.load())
        assertEquals(
            "{not-json",
            settingsStore.getString(SharedPreferencesProfileStore.KEY_PROFILES_BACKUP),
        )
    }

    @Test
    fun `清理只删除旧版单份配置键`() {
        settingsStore.update(
            put = mapOf(
                SharedPreferencesProfileStore.KEY_PROFILES to "{}",
                "llm_base_url" to "https://api.example.test/v1",
                "llm_model" to "qwen-plus",
                "llm_api_key_encrypted" to "enc:old",
                "llm_api_key" to "old-plain-key",
            ),
            remove = emptySet(),
        )

        store.clearLegacyConfig()

        assertNull(settingsStore.getString("llm_base_url"))
        assertNull(settingsStore.getString("llm_model"))
        assertNull(settingsStore.getString("llm_api_key_encrypted"))
        assertNull(settingsStore.getString("llm_api_key"))
        assertEquals("{}", settingsStore.getString(SharedPreferencesProfileStore.KEY_PROFILES))
    }

    @Test
    fun `清空只删除档案快照`() {
        settingsStore.update(
            put = mapOf(
                SharedPreferencesProfileStore.KEY_PROFILES to "{}",
                "unrelated" to "value",
            ),
            remove = emptySet(),
        )

        store.clear()

        assertNull(settingsStore.getString(SharedPreferencesProfileStore.KEY_PROFILES))
        assertEquals("value", settingsStore.getString("unrelated"))
    }

    internal class InMemorySettingsStore : SettingsStore {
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
}
