package com.ohmytv.core.settings

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 落盘用的档案记录。
 *
 * [encryptedApiKey] 是每份档案独立加密后的密文；空字符串表示本地端点未填写 Key。
 * 该对象不得携带明文 Key。
 */
@Serializable
data class StoredLlmProfile(
    val id: String,
    val name: String,
    val providerId: String? = null,
    val endpoint: String,
    val encryptedApiKey: String = "",
    val model: String,
)

/** 档案列表与唯一生效档案的持久化快照。 */
@Serializable
data class ProfileSnapshot(
    val profiles: List<StoredLlmProfile> = emptyList(),
    val activeProfileId: String? = null,
)

/** 档案快照的 JSON 编解码；损坏数据按空快照处理。 */
object ProfileSnapshotCodec {
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(snapshot: ProfileSnapshot): String =
        json.encodeToString(snapshot)

    /** 解码失败时返回 null，调用方可以先备份原始数据再回退空快照。 */
    fun decodeOrNull(raw: String): ProfileSnapshot? =
        runCatching { json.decodeFromString<ProfileSnapshot>(raw) }.getOrNull()

    fun decode(raw: String): ProfileSnapshot =
        decodeOrNull(raw) ?: ProfileSnapshot()
}

/** API Key 加解密抽象；实现负责密钥托管，调用方只处理密文。 */
interface ProfileCipher {
    fun encrypt(plain: String): String

    fun decrypt(encoded: String): String

    /** 删除底层密钥；密钥永久失效或解密失败时调用。 */
    fun reset()
}

/** 档案快照的持久化边界。 */
interface ProfileStore {
    fun load(): ProfileSnapshot

    fun save(snapshot: ProfileSnapshot)

    fun clear()

    /** 清理旧版单份配置键；默认无操作，Android 存储实现会删除旧键。 */
    fun clearLegacyConfig() = Unit
}
