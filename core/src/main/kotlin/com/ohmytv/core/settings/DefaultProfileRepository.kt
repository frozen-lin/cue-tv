package com.ohmytv.core.settings

/**
 * 基于 [ProfileStore] 和 [ProfileCipher] 的档案仓库。
 *
 * - 每份 API Key 独立加密后写入存储，明文只在内存中出现。
 * - 保存新档案或更新档案都会把它设为唯一生效档案。
 * - 删除生效档案后回退到列表第一份。
 * - 解密失败视为密钥不可用：重置密钥并清除全部密文，要求用户重新填写。
 */
class DefaultProfileRepository(
    private val store: ProfileStore,
    private val cipher: ProfileCipher,
) : ProfileRepository {

    private val lock = Any()

    init {
        // 不做旧配置迁移；首次构造时删除旧版单份配置键。
        store.clearLegacyConfig()
    }

    override fun listProfiles(): List<LlmProfile> = synchronized(lock) {
        readAll().profiles
    }

    override fun listSummaries(): List<LlmProfileSummary> = synchronized(lock) {
        val loaded = readAll()
        val activeId = activeId(loaded.snapshot)
        loaded.profiles.map { profile -> profile.toSummary(profile.id == activeId) }
    }

    override fun activeProfile(): LlmProfile? = synchronized(lock) {
        val loaded = readAll()
        val id = activeId(loaded.snapshot) ?: return@synchronized null
        loaded.profiles.firstOrNull { it.id == id }
    }

    override fun activeProfileId(): String? = synchronized(lock) {
        activeId(store.load())
    }

    override fun saveProfile(profile: LlmProfile): LlmProfile = synchronized(lock) {
        val loaded = readAll()
        val requestedId = profile.id.trim()
        val existing = loaded.profiles.firstOrNull { it.id == requestedId }
        val resolved = LlmProfileResolver.resolve(profile, existing)
        resolved.validationError()?.let { throw LlmProfileValidationException(it) }

        val resolvedProfile = resolved.profile
        val encryptedKey = if (resolvedProfile.apiKey.isEmpty()) {
            ""
        } else {
            runCatching { cipher.encrypt(resolvedProfile.apiKey) }
                .getOrElse { error ->
                    throw IllegalStateException("无法安全保存 API Key", error)
                }
        }
        val stored = StoredLlmProfile(
            id = resolvedProfile.id,
            name = resolvedProfile.name,
            providerId = resolvedProfile.providerId,
            endpoint = resolvedProfile.endpoint,
            encryptedApiKey = encryptedKey,
            model = resolvedProfile.model,
        )
        val existingIndex = loaded.snapshot.profiles.indexOfFirst { it.id == stored.id }
        val profiles = if (existingIndex >= 0) {
            loaded.snapshot.profiles.toMutableList()
                .also { it[existingIndex] = stored }
                .toList()
        } else {
            loaded.snapshot.profiles + stored
        }
        store.save(
            ProfileSnapshot(
                profiles = profiles,
                activeProfileId = stored.id,
            ),
        )
        resolvedProfile
    }

    override fun activateProfile(id: String): Boolean = synchronized(lock) {
        val snapshot = store.load()
        if (snapshot.profiles.none { it.id == id }) {
            return@synchronized false
        }
        store.save(snapshot.copy(activeProfileId = id))
        true
    }

    override fun deleteProfile(id: String): Boolean = synchronized(lock) {
        val snapshot = store.load()
        val remaining = snapshot.profiles.filterNot { it.id == id }
        if (remaining.size == snapshot.profiles.size) {
            return@synchronized false
        }
        val nextActiveId = when {
            snapshot.activeProfileId != id && remaining.any { it.id == snapshot.activeProfileId } ->
                snapshot.activeProfileId
            else -> remaining.firstOrNull()?.id
        }
        store.save(
            ProfileSnapshot(
                profiles = remaining,
                activeProfileId = nextActiveId,
            ),
        )
        true
    }

    /**
     * 读取快照并解密全部 Key。
     *
     * 任一 Key 解密失败时无法区分单条损坏与 Keystore 密钥失效，
     * 因此统一重置密钥并清除全部密文，避免反复失败和残留不可用凭证。
     */
    private fun readAll(): LoadedSnapshot {
        val snapshot = store.load()
        var decryptionFailed = false
        val profiles = snapshot.profiles.map { stored ->
            val apiKey = if (stored.encryptedApiKey.isEmpty()) {
                ""
            } else {
                runCatching { cipher.decrypt(stored.encryptedApiKey) }
                    .getOrElse {
                        decryptionFailed = true
                        ""
                    }
            }
            stored.toProfile(apiKey)
        }
        if (!decryptionFailed) {
            return LoadedSnapshot(snapshot, profiles)
        }
        cipher.reset()
        val cleaned = snapshot.copy(
            profiles = snapshot.profiles.map { it.copy(encryptedApiKey = "") },
        )
        store.save(cleaned)
        return LoadedSnapshot(
            snapshot = cleaned,
            profiles = cleaned.profiles.map { it.toProfile("") },
        )
    }

    private fun activeId(snapshot: ProfileSnapshot): String? =
        snapshot.activeProfileId?.takeIf { id -> snapshot.profiles.any { it.id == id } }
            ?: snapshot.profiles.firstOrNull()?.id

    private fun StoredLlmProfile.toProfile(apiKey: String): LlmProfile = LlmProfile(
        id = id,
        name = name,
        providerId = providerId,
        endpoint = endpoint,
        apiKey = apiKey,
        model = model,
    )

    private data class LoadedSnapshot(
        val snapshot: ProfileSnapshot,
        val profiles: List<LlmProfile>,
    )
}
