package com.ohmytv.agent.settings

import android.content.SharedPreferences
import com.ohmytv.core.settings.ProfileSnapshot
import com.ohmytv.core.settings.ProfileSnapshotCodec
import com.ohmytv.core.settings.ProfileStore

/**
 * 用 SharedPreferences 保存档案快照。
 *
 * 档案列表整体序列化为 JSON；每份 API Key 在写入前已经由仓库独立加密，
 * 因此这里只会看到密文。旧版单份配置键不做迁移，构造仓库时直接删除。
 */
class SharedPreferencesProfileStore(
    private val store: SettingsStore,
) : ProfileStore {

    constructor(prefs: SharedPreferences) : this(SharedPreferencesSettingsStore(prefs))

    override fun load(): ProfileSnapshot {
        val raw = store.getString(KEY_PROFILES) ?: return ProfileSnapshot()
        val snapshot = ProfileSnapshotCodec.decodeOrNull(raw)
        if (snapshot == null) {
            // 保留损坏数据，避免下一次保存直接覆盖原始内容。
            store.update(
                put = mapOf(KEY_PROFILES_BACKUP to raw),
                remove = emptySet(),
            )
            return ProfileSnapshot()
        }
        return snapshot
    }

    override fun save(snapshot: ProfileSnapshot) {
        store.update(
            put = mapOf(KEY_PROFILES to ProfileSnapshotCodec.encode(snapshot)),
            remove = emptySet(),
        )
    }

    override fun clear() {
        store.update(put = emptyMap(), remove = setOf(KEY_PROFILES))
    }

    override fun clearLegacyConfig() {
        store.update(put = emptyMap(), remove = LEGACY_KEYS)
    }

    internal companion object {
        const val KEY_PROFILES: String = "llm_profiles_v1"
        const val KEY_PROFILES_BACKUP: String = "llm_profiles_v1_backup"

        private const val KEY_LEGACY_BASE_URL: String = "llm_base_url"
        private const val KEY_LEGACY_MODEL: String = "llm_model"
        private const val KEY_LEGACY_API_KEY_ENCRYPTED: String = "llm_api_key_encrypted"
        private const val KEY_LEGACY_API_KEY_PLAIN: String = "llm_api_key"

        val LEGACY_KEYS: Set<String> = setOf(
            KEY_LEGACY_BASE_URL,
            KEY_LEGACY_MODEL,
            KEY_LEGACY_API_KEY_ENCRYPTED,
            KEY_LEGACY_API_KEY_PLAIN,
        )
    }
}
