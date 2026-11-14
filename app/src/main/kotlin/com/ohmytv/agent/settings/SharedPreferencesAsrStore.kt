package com.ohmytv.agent.settings

import android.content.SharedPreferences
import com.ohmytv.core.asr.AsrSnapshot
import com.ohmytv.core.asr.AsrSnapshotCodec
import com.ohmytv.core.asr.AsrStore

/**
 * 用 SharedPreferences 保存单份 ASR 配置快照。
 *
 * 密钥在写入前已由仓库用 Android Keystore 独立加密，这里只保存密文。
 * 与档案共用同一个 SharedPreferences 文件，键名互相独立。
 */
class SharedPreferencesAsrStore(
    private val store: SettingsStore,
) : AsrStore {

    constructor(prefs: SharedPreferences) : this(SharedPreferencesSettingsStore(prefs))

    override fun load(): AsrSnapshot {
        val raw = store.getString(KEY_ASR) ?: return AsrSnapshot()
        val snapshot = AsrSnapshotCodec.decodeOrNull(raw)
        if (snapshot == null) {
            // 保留损坏数据，避免下一次保存直接覆盖原始内容。
            store.update(
                put = mapOf(KEY_ASR_BACKUP to raw),
                remove = emptySet(),
            )
            return AsrSnapshot()
        }
        return snapshot
    }

    override fun save(snapshot: AsrSnapshot) {
        store.update(
            put = mapOf(KEY_ASR to AsrSnapshotCodec.encode(snapshot)),
            remove = emptySet(),
        )
    }

    override fun clear() {
        store.update(put = emptyMap(), remove = setOf(KEY_ASR))
    }

    internal companion object {
        const val KEY_ASR: String = "asr_config_v1"
        const val KEY_ASR_BACKUP: String = "asr_config_v1_backup"
    }
}
