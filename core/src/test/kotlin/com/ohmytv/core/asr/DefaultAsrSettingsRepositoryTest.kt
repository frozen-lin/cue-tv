package com.ohmytv.core.asr

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DefaultAsrSettingsRepositoryTest {

    private val store = InMemoryAsrStore()
    private val cipher = FakeAsrCipher()
    private val repository = DefaultAsrSettingsRepository(store, cipher)

    @Test
    fun `未配置时读取返回 null`() {
        assertNull(repository.loadAsrConfig())
    }

    @Test
    fun `保存时两个密钥分别加密落盘且不出现明文`() {
        repository.saveAsrConfig(
            AsrConfig(secretId = "{{SECRET_nqdz991a}}", secretKey = "0056#e3b0"),
        )

        val stored = store.snapshot.config
        assertTrue(stored != null)
        assertEquals("tencent", stored.provider)
        assertTrue(stored.encryptedSecretId.startsWith("enc:"))
        assertTrue(stored.encryptedSecretKey.startsWith("enc:"))
        assertFalse(stored.encryptedSecretId.contains("{{SECRET_nqdz991a}}"))
        assertFalse(stored.encryptedSecretKey.contains("0056#e3b0"))
    }

    @Test
    fun `保存后可读回明文且状态完整`() {
        repository.saveAsrConfig(
            AsrConfig(provider = "tencent", secretId = "id-value", secretKey = "key-value"),
        )

        val loaded = repository.loadAsrConfig()

        assertTrue(loaded != null)
        assertEquals("tencent", loaded.provider)
        assertEquals("id-value", loaded.secretId)
        assertEquals("key-value", loaded.secretKey)
        assertTrue(loaded.isConfigured())
    }

    @Test
    fun `空密钥以空密文保存并读回未配置`() {
        repository.saveAsrConfig(AsrConfig())

        val stored = store.snapshot.config
        assertTrue(stored != null)
        assertEquals("", stored.encryptedSecretId)
        assertEquals("", stored.encryptedSecretKey)

        val loaded = repository.loadAsrConfig()
        assertTrue(loaded != null)
        assertEquals("tencent", loaded.provider)
        assertFalse(loaded.hasSecretId())
        assertFalse(loaded.hasSecretKey())
    }

    @Test
    fun `解密失败重置密钥并清空存储`() {
        repository.saveAsrConfig(AsrConfig(secretId = "id-value", secretKey = "key-value"))
        cipher.failDecrypt = true

        assertNull(repository.loadAsrConfig())
        assertEquals(1, cipher.resetCount)
        assertNull(store.snapshot.config)
    }

    @Test
    fun `加密失败抛出异常且不落盘`() {
        cipher.failEncrypt = true

        assertFailsWith<IllegalStateException> {
            repository.saveAsrConfig(AsrConfig(secretId = "id-value", secretKey = "key-value"))
        }
        assertNull(store.snapshot.config)
    }

    @Test
    fun `清除配置后回到未配置`() {
        repository.saveAsrConfig(AsrConfig(secretId = "id-value", secretKey = "key-value"))

        repository.clearAsrConfig()

        assertNull(repository.loadAsrConfig())
        assertNull(store.snapshot.config)
    }

    private class InMemoryAsrStore : AsrStore {
        var snapshot: AsrSnapshot = AsrSnapshot()

        override fun load(): AsrSnapshot = snapshot

        override fun save(snapshot: AsrSnapshot) {
            this.snapshot = snapshot
        }

        override fun clear() {
            snapshot = AsrSnapshot()
        }
    }

    private class FakeAsrCipher : com.ohmytv.core.settings.ProfileCipher {
        var failEncrypt: Boolean = false
        var failDecrypt: Boolean = false
        var resetCount: Int = 0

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
            resetCount += 1
        }
    }
}
