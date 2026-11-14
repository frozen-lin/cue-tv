package com.ohmytv.agent.settings

import com.ohmytv.core.asr.AsrConfig
import com.ohmytv.core.asr.AsrSnapshot
import com.ohmytv.core.asr.DefaultAsrSettingsRepository
import com.ohmytv.core.asr.StoredAsrConfig
import com.ohmytv.core.settings.ProfileCipher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SharedPreferencesAsrStoreTest {

    private val settingsStore = SharedPreferencesProfileStoreTest.InMemorySettingsStore()
    private val store = SharedPreferencesAsrStore(settingsStore)

    @Test
    fun `保存后可以读取 ASR 快照`() {
        val snapshot = AsrSnapshot(
            config = StoredAsrConfig(
                provider = "tencent",
                encryptedSecretId = "enc:id",
                encryptedSecretKey = "enc:key",
            ),
        )

        store.save(snapshot)

        assertEquals(snapshot, store.load())
        assertTrue(settingsStore.values.containsKey(SharedPreferencesAsrStore.KEY_ASR))
    }

    @Test
    fun `空存储返回空快照`() {
        assertEquals(AsrSnapshot(), store.load())
    }

    @Test
    fun `损坏的 JSON 返回空快照并保留备份`() {
        settingsStore.update(
            put = mapOf(SharedPreferencesAsrStore.KEY_ASR to "{not-json"),
            remove = emptySet(),
        )

        assertEquals(AsrSnapshot(), store.load())
        assertEquals(
            "{not-json",
            settingsStore.getString(SharedPreferencesAsrStore.KEY_ASR_BACKUP),
        )
    }

    @Test
    fun `清空只删除 ASR 快照`() {
        settingsStore.update(
            put = mapOf(
                SharedPreferencesAsrStore.KEY_ASR to "{}",
                "unrelated" to "value",
            ),
            remove = emptySet(),
        )

        store.clear()

        assertNull(settingsStore.getString(SharedPreferencesAsrStore.KEY_ASR))
        assertEquals("value", settingsStore.getString("unrelated"))
    }

    @Test
    fun `仓库落盘的快照不含明文密钥`() {
        val repository = DefaultAsrSettingsRepository(store, FakeAsrCipher())

        repository.saveAsrConfig(AsrConfig(secretId = "id-value", secretKey = "key-value"))

        val raw = settingsStore.getString(SharedPreferencesAsrStore.KEY_ASR)
        assertTrue(raw != null)
        assertFalse(raw.contains("id-value"))
        assertFalse(raw.contains("key-value"))
        assertTrue(raw.contains("enc:"))
        assertEquals("id-value", repository.loadAsrConfig()?.secretId)
        assertEquals("key-value", repository.loadAsrConfig()?.secretKey)
    }

    private class FakeAsrCipher : ProfileCipher {
        override fun encrypt(plain: String): String = "enc:" + plain.reversed()

        override fun decrypt(encoded: String): String = encoded.removePrefix("enc:").reversed()

        override fun reset() = Unit
    }
}
