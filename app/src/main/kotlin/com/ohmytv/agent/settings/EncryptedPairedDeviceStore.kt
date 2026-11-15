package com.ohmytv.agent.settings

import android.content.SharedPreferences
import com.ohmytv.core.pairing.PairedDevice
import com.ohmytv.core.pairing.PairedDeviceSnapshot
import com.ohmytv.core.pairing.PairedDeviceStore
import com.ohmytv.core.settings.ProfileCipher
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 已配对设备使用独立 Keystore 别名，避免与 LLM / ASR 密钥互相牵连重置。 */
internal const val PAIRED_DEVICE_KEY_ALIAS = "tv_agent_paired_device"

/**
 * 已配对设备的落盘实现：快照整体以 JSON 写入 SharedPreferences，凭据哈希逐条加密。
 *
 * 磁盘上只有密文；密文绑定本机 Keystore 密钥，存储文件被复制到另一台电视也无法还原出可用凭据。
 * 单条密文解不开时只丢弃该设备（需要重新配对），其余设备与连接序号继续可用。
 */
class EncryptedPairedDeviceStore(
    private val store: SettingsStore,
    private val cipher: ProfileCipher,
) : PairedDeviceStore {

    constructor(prefs: SharedPreferences) : this(
        SharedPreferencesSettingsStore(prefs),
        AndroidKeystoreSettingsCipher(PAIRED_DEVICE_KEY_ALIAS),
    )

    override fun load(): PairedDeviceSnapshot {
        val raw = store.getString(KEY_PAIRED_DEVICES) ?: return PairedDeviceSnapshot()
        val stored = runCatching { json.decodeFromString<StoredPairedDevices>(raw) }.getOrNull()
        if (stored == null) {
            // 保留无法解析的原始数据，避免下一次保存直接覆盖。
            store.update(put = mapOf(KEY_PAIRED_DEVICES_BACKUP to raw), remove = emptySet())
            return PairedDeviceSnapshot()
        }
        return PairedDeviceSnapshot(
            devices = stored.devices.mapNotNull { it.toDevice() },
            lastIssuedSeq = stored.lastIssuedSeq,
        )
    }

    override fun save(snapshot: PairedDeviceSnapshot) {
        val stored = StoredPairedDevices(
            devices = snapshot.devices.map { device ->
                StoredPairedDevice(
                    id = device.id,
                    name = device.name,
                    encryptedCredentialHash = encrypt(device),
                    lastConnectedSeq = device.lastConnectedSeq,
                    pairedAtMillis = device.pairedAtMillis,
                )
            },
            lastIssuedSeq = snapshot.lastIssuedSeq,
        )
        store.update(
            put = mapOf(KEY_PAIRED_DEVICES to json.encodeToString(stored)),
            remove = emptySet(),
        )
    }

    override fun clear() {
        store.update(put = emptyMap(), remove = setOf(KEY_PAIRED_DEVICES))
    }

    private fun encrypt(device: PairedDevice): String =
        runCatching { cipher.encrypt(device.credentialHash) }
            .getOrElse { error -> throw IllegalStateException("无法安全保存设备凭据", error) }

    private fun StoredPairedDevice.toDevice(): PairedDevice? = runCatching {
        PairedDevice(
            id = id,
            name = name,
            credentialHash = cipher.decrypt(encryptedCredentialHash),
            lastConnectedSeq = lastConnectedSeq,
            pairedAtMillis = pairedAtMillis,
        )
    }.getOrNull()

    internal companion object {
        const val KEY_PAIRED_DEVICES: String = "paired_devices_v1"
        const val KEY_PAIRED_DEVICES_BACKUP: String = "paired_devices_v1_backup"

        private val json: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}

@Serializable
private data class StoredPairedDevices(
    val devices: List<StoredPairedDevice> = emptyList(),
    val lastIssuedSeq: Long = 0L,
)

@Serializable
private data class StoredPairedDevice(
    val id: String,
    val name: String,
    val encryptedCredentialHash: String,
    val lastConnectedSeq: Long,
    val pairedAtMillis: Long,
)
