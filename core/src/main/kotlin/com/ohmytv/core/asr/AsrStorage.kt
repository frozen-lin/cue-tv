package com.ohmytv.core.asr

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 落盘用的 ASR 配置记录。
 *
 * 两个密钥字段分别独立加密；空字符串表示未填写。
 * 该对象不得携带明文密钥。
 */
@Serializable
data class StoredAsrConfig(
    val provider: String = AsrConfig.DEFAULT_PROVIDER,
    val encryptedSecretId: String = "",
    val encryptedSecretKey: String = "",
)

/** 单份 ASR 配置的持久化快照。 */
@Serializable
data class AsrSnapshot(
    val config: StoredAsrConfig? = null,
)

/** ASR 快照的 JSON 编解码；损坏数据按空快照处理。 */
object AsrSnapshotCodec {
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(snapshot: AsrSnapshot): String =
        json.encodeToString(snapshot)

    /** 解码失败时返回 null，调用方可以先备份原始数据再回退空快照。 */
    fun decodeOrNull(raw: String): AsrSnapshot? =
        runCatching { json.decodeFromString<AsrSnapshot>(raw) }.getOrNull()

    fun decode(raw: String): AsrSnapshot =
        decodeOrNull(raw) ?: AsrSnapshot()
}

/** ASR 快照的持久化边界。 */
interface AsrStore {
    fun load(): AsrSnapshot

    fun save(snapshot: AsrSnapshot)

    fun clear()
}
