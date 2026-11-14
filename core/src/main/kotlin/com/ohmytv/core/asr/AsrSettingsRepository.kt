package com.ohmytv.core.asr

import com.ohmytv.core.settings.ProfileCipher

/**
 * ASR 配置仓库。单份读写，不引入列表或生效档案概念。
 *
 * [loadAsrConfig] 仅供运行时构造 ASR 客户端；对外响应只能使用掩码后的状态。
 */
interface AsrSettingsRepository {
    fun loadAsrConfig(): AsrConfig?

    fun saveAsrConfig(config: AsrConfig)

    fun clearAsrConfig()
}

/**
 * 基于 [AsrStore] 和 [ProfileCipher] 的单份 ASR 仓库。
 *
 * - 两个密钥独立加密后写入存储，明文只在内存中出现。
 * - 解密失败视为 Keystore 密钥不可用：重置密钥并清空密文，要求用户重新填写。
 */
class DefaultAsrSettingsRepository(
    private val store: AsrStore,
    private val cipher: ProfileCipher,
) : AsrSettingsRepository {

    private val lock = Any()

    override fun loadAsrConfig(): AsrConfig? = synchronized(lock) {
        val stored = store.load().config ?: return@synchronized null
        val secretId = decrypt(stored.encryptedSecretId)
        val secretKey = decrypt(stored.encryptedSecretKey)
        if (secretId is DecryptResult.Failure || secretKey is DecryptResult.Failure) {
            cipher.reset()
            store.clear()
            return@synchronized null
        }
        AsrConfig(
            provider = AsrSettingsValidator.normalizeProvider(stored.provider),
            secretId = (secretId as DecryptResult.Success).value,
            secretKey = (secretKey as DecryptResult.Success).value,
        )
    }

    override fun saveAsrConfig(config: AsrConfig) = synchronized(lock) {
        val secretId = config.secretId.trim()
        val secretKey = config.secretKey.trim()
        store.save(
            AsrSnapshot(
                config = StoredAsrConfig(
                    provider = AsrSettingsValidator.normalizeProvider(config.provider),
                    encryptedSecretId = encrypt(secretId),
                    encryptedSecretKey = encrypt(secretKey),
                ),
            ),
        )
    }

    override fun clearAsrConfig() = synchronized(lock) {
        store.clear()
    }

    private fun decrypt(encoded: String): DecryptResult =
        if (encoded.isEmpty()) {
            DecryptResult.Success("")
        } else {
            runCatching { DecryptResult.Success(cipher.decrypt(encoded)) }
                .getOrElse { DecryptResult.Failure }
        }

    private fun encrypt(plain: String): String =
        if (plain.isEmpty()) {
            ""
        } else {
            runCatching { cipher.encrypt(plain) }
                .getOrElse { error -> throw IllegalStateException("无法安全保存 ASR 密钥", error) }
        }

    private sealed interface DecryptResult {
        data class Success(val value: String) : DecryptResult

        object Failure : DecryptResult
    }
}
