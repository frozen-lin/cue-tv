package com.ohmytv.core.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DefaultProfileRepositoryTest {

    private val store = InMemoryProfileStore()
    private val cipher = FakeProfileCipher()
    private val repository = DefaultProfileRepository(store, cipher)

    @Test
    fun `构造时清理旧版单份配置键`() {
        assertEquals(1, store.legacyCleanupCount)
    }

    @Test
    fun `保存档案时 Key 以密文落盘并可读回`() {
        val saved = repository.saveProfile(profile(apiKey = "sk-1234567890"))

        assertEquals("sk-1234567890", saved.apiKey)
        val stored = store.snapshot.profiles.single()
        assertEquals("p1", stored.id)
        assertTrue(stored.encryptedApiKey.startsWith("enc:"))
        assertFalse(stored.encryptedApiKey.contains("sk-1234567890"))
        assertEquals("p1", store.snapshot.activeProfileId)
        assertEquals("sk-1234567890", repository.activeProfile()?.apiKey)
    }

    @Test
    fun `每份档案的 Key 独立加密`() {
        repository.saveProfile(profile(id = "p1", apiKey = "key-one-1111"))
        repository.saveProfile(profile(id = "p2", apiKey = "key-two-2222"))

        val encrypted = store.snapshot.profiles.map { it.encryptedApiKey }
        assertEquals(2, encrypted.distinct().size)
        assertTrue(encrypted.none { it.contains("key-one-1111") || it.contains("key-two-2222") })
    }

    @Test
    fun `保存新档案会激活并保持唯一生效`() {
        repository.saveProfile(profile(id = "p1"))
        repository.saveProfile(profile(id = "p2"))

        assertEquals("p2", repository.activeProfileId())
        assertEquals(listOf("p1", "p2"), repository.listProfiles().map { it.id })
        val summaries = repository.listSummaries()
        assertFalse(summaries.single { it.id == "p1" }.active)
        assertTrue(summaries.single { it.id == "p2" }.active)
    }

    @Test
    fun `激活已有档案`() {
        repository.saveProfile(profile(id = "p1"))
        repository.saveProfile(profile(id = "p2"))

        assertTrue(repository.activateProfile("p1"))
        assertEquals("p1", repository.activeProfileId())

        assertFalse(repository.activateProfile("missing"))
        assertEquals("p1", repository.activeProfileId())
    }

    @Test
    fun `删除生效档案后回退到列表第一份`() {
        repository.saveProfile(profile(id = "p1"))
        repository.saveProfile(profile(id = "p2"))
        repository.saveProfile(profile(id = "p3"))

        assertTrue(repository.deleteProfile("p3"))

        assertEquals("p1", repository.activeProfileId())
        assertEquals(listOf("p1", "p2"), repository.listProfiles().map { it.id })
    }

    @Test
    fun `删除非生效档案保持当前生效`() {
        repository.saveProfile(profile(id = "p1"))
        repository.saveProfile(profile(id = "p2"))
        repository.saveProfile(profile(id = "p3"))

        assertTrue(repository.deleteProfile("p2"))

        assertEquals("p3", repository.activeProfileId())
        assertEquals(listOf("p1", "p3"), repository.listProfiles().map { it.id })
        assertFalse(repository.deleteProfile("missing"))
    }

    @Test
    fun `删除最后一份档案后回到未配置`() {
        repository.saveProfile(profile())

        assertTrue(repository.deleteProfile("p1"))

        assertNull(repository.activeProfile())
        assertNull(repository.activeProfileId())
        assertTrue(repository.listProfiles().isEmpty())
        assertTrue(repository.listSummaries().isEmpty())
    }

    @Test
    fun `更新同主机留空 Key 时沿用旧 Key 且不重复档案`() {
        repository.saveProfile(profile(apiKey = "sk-old-1234"))

        val updated = repository.saveProfile(
            profile(apiKey = "", endpoint = "https://api.example.test/v2", model = "new-model"),
        )

        assertEquals("sk-old-1234", updated.apiKey)
        assertEquals(1, repository.listProfiles().size)
        assertEquals("new-model", repository.activeProfile()?.model)
        assertEquals("https://api.example.test/v2", repository.activeProfile()?.endpoint)
    }

    @Test
    fun `更换主机且留空 Key 时拒绝并保留旧档案`() {
        repository.saveProfile(profile(apiKey = "sk-old-1234"))

        val error = assertFailsWith<LlmProfileValidationException> {
            repository.saveProfile(
                profile(apiKey = "", endpoint = "https://evil.example.test/v1"),
            )
        }

        assertTrue(error.message!!.contains("重新填写 API Key"))
        assertEquals("https://api.example.test/v1", repository.activeProfile()?.endpoint)
        assertEquals("sk-old-1234", repository.activeProfile()?.apiKey)
    }

    @Test
    fun `本地端点允许空 Key 且不写入密文`() {
        val saved = repository.saveProfile(
            profile(endpoint = "http://192.168.1.10:11434/v1", apiKey = "", model = "qwen2.5"),
        )

        assertEquals("", saved.apiKey)
        assertEquals("", store.snapshot.profiles.single().encryptedApiKey)
        assertTrue(repository.activeProfile()!!.isComplete())
    }

    @Test
    fun `云端端点拒绝空 Key`() {
        assertFailsWith<LlmProfileValidationException> {
            repository.saveProfile(profile(apiKey = ""))
        }
        assertTrue(store.snapshot.profiles.isEmpty())
    }

    @Test
    fun `切换到本地端点时不复用旧 Key`() {
        repository.saveProfile(profile(apiKey = "sk-old-1234"))

        val saved = repository.saveProfile(
            profile(endpoint = "http://192.168.1.10:11434/v1", apiKey = "", model = "qwen2.5"),
        )

        assertEquals("", saved.apiKey)
        assertEquals("", store.snapshot.profiles.single().encryptedApiKey)
    }

    @Test
    fun `档案名称端点模型校验失败时不落盘`() {
        assertFailsWith<LlmProfileValidationException> {
            repository.saveProfile(profile(name = " "))
        }
        assertFailsWith<LlmProfileValidationException> {
            repository.saveProfile(profile(endpoint = "ftp://api.example.test/v1"))
        }
        assertFailsWith<LlmProfileValidationException> {
            repository.saveProfile(profile(model = " "))
        }
        assertTrue(store.snapshot.profiles.isEmpty())
    }

    @Test
    fun `加密失败时不落盘且不泄露明文`() {
        cipher.failEncrypt = true

        val error = assertFailsWith<IllegalStateException> {
            repository.saveProfile(profile(apiKey = "sk-1234567890"))
        }

        assertFalse(error.message.orEmpty().contains("sk-1234567890"))
        assertTrue(store.snapshot.profiles.isEmpty())
    }

    @Test
    fun `全部密文解密失败时清除全部密文并重置密钥`() {
        repository.saveProfile(profile(id = "p1"))
        repository.saveProfile(profile(id = "p2"))
        cipher.failDecrypt = true

        val profiles = repository.listProfiles()

        assertTrue(profiles.all { it.apiKey.isEmpty() })
        assertTrue(store.snapshot.profiles.all { it.encryptedApiKey.isEmpty() })
        assertEquals(1, cipher.resetCount)
    }

    @Test
    fun `单条密文解密失败时只清除该条`() {
        repository.saveProfile(profile(id = "p1", apiKey = "key-one-1111"))
        repository.saveProfile(profile(id = "p2", apiKey = "key-two-2222"))
        val p1Encrypted = store.snapshot.profiles.first { it.id == "p1" }.encryptedApiKey
        val p2Encrypted = store.snapshot.profiles.first { it.id == "p2" }.encryptedApiKey
        cipher.failDecryptEncoded = p1Encrypted

        val profiles = repository.listProfiles()

        assertEquals("", profiles.first { it.id == "p1" }.apiKey)
        assertEquals("key-two-2222", profiles.first { it.id == "p2" }.apiKey)
        assertEquals(0, cipher.resetCount)
        assertEquals("", store.snapshot.profiles.first { it.id == "p1" }.encryptedApiKey)
        assertEquals(p2Encrypted, store.snapshot.profiles.first { it.id == "p2" }.encryptedApiKey)
    }

    @Test
    fun `存储中的生效 ID 失效时回退第一份`() {
        store.snapshot = ProfileSnapshot(
            profiles = listOf(stored("p1"), stored("p2")),
            activeProfileId = "missing",
        )

        assertEquals("p1", repository.activeProfileId())
        assertEquals("p1", repository.activeProfile()?.id)
        assertTrue(repository.listSummaries().single { it.id == "p1" }.active)
    }

    @Test
    fun `摘要不包含明文 Key`() {
        repository.saveProfile(profile(apiKey = "sk-1234567890"))

        val summary = repository.listSummaries().single()

        assertFalse(summary.toString().contains("sk-1234567890"))
        assertNotNull(summary.maskedApiKey)
        assertTrue(summary.maskedApiKey!!.contains("****"))
        assertTrue(summary.configured)
    }

    @Test
    fun `空仓库返回空列表和空生效档案`() {
        assertTrue(repository.listProfiles().isEmpty())
        assertTrue(repository.listSummaries().isEmpty())
        assertNull(repository.activeProfile())
        assertNull(repository.activeProfileId())
    }

    private fun profile(
        id: String = "p1",
        name: String = "档案一",
        endpoint: String = "https://api.example.test/v1",
        apiKey: String = "sk-1234567890",
        model: String = "qwen-plus",
    ): LlmProfile = LlmProfile(
        id = id,
        name = name,
        endpoint = endpoint,
        apiKey = apiKey,
        model = model,
    )

    private fun stored(id: String): StoredLlmProfile = StoredLlmProfile(
        id = id,
        name = "档案$id",
        providerId = null,
        endpoint = "https://api.example.test/v1",
        encryptedApiKey = "",
        model = "qwen-plus",
    )

    private class InMemoryProfileStore(
        var snapshot: ProfileSnapshot = ProfileSnapshot(),
    ) : ProfileStore {
        var legacyCleanupCount: Int = 0

        override fun load(): ProfileSnapshot = snapshot

        override fun save(snapshot: ProfileSnapshot) {
            this.snapshot = snapshot
        }

        override fun clear() {
            snapshot = ProfileSnapshot()
        }

        override fun clearLegacyConfig() {
            legacyCleanupCount += 1
        }
    }

    private class FakeProfileCipher : ProfileCipher {
        var failEncrypt: Boolean = false
        var failDecrypt: Boolean = false
        var failDecryptEncoded: String? = null
        var resetCount: Int = 0

        override fun encrypt(plain: String): String {
            if (failEncrypt) {
                error("encrypt failed")
            }
            return "enc:" + plain.reversed()
        }

        override fun decrypt(encoded: String): String {
            if (failDecrypt || encoded == failDecryptEncoded) {
                error("decrypt failed")
            }
            return encoded.removePrefix("enc:").reversed()
        }

        override fun reset() {
            resetCount += 1
        }
    }
}
