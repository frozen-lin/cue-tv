package com.ohmytv.core.asr

import com.ohmytv.core.settings.LlmSettings

/**
 * ASR 配置。单份、独立于 LLM 多档案机制；provider 预留厂商扩展，默认腾讯云。
 *
 * secretId / secretKey 只保存在加密存储中，展示层必须使用掩码方法。
 */
data class AsrConfig(
    val provider: String = DEFAULT_PROVIDER,
    val secretId: String = "",
    val secretKey: String = "",
) {
    fun hasSecretId(): Boolean = secretId.isNotBlank()

    fun hasSecretKey(): Boolean = secretKey.isNotBlank()

    fun isConfigured(): Boolean = hasSecretId() && hasSecretKey()

    fun maskedSecretId(): String = maskSecret(secretId)

    fun maskedSecretKey(): String = maskSecret(secretKey)

    /** 避免 data class 默认 toString 把 SecretId / SecretKey 明文带进日志或异常信息。 */
    override fun toString(): String =
        "AsrConfig(provider=$provider, secretId=${maskedSecretId()}, secretKey=${maskedSecretKey()})"

    companion object {
        const val DEFAULT_PROVIDER: String = "tencent"

        /** 复用 LLM Key 的掩码规则，保持脱敏口径一致。 */
        fun maskSecret(raw: String): String = LlmSettings.maskApiKey(raw)
    }
}

/** ASR 配置校验；空密钥表示未配置，只约束长度与非法字符。 */
object AsrSettingsValidator {
    const val MAX_PROVIDER_LENGTH: Int = 64
    const val MAX_SECRET_ID_LENGTH: Int = 1_024
    const val MAX_SECRET_KEY_LENGTH: Int = 4_096

    /** 返回中文错误信息；null 表示通过。 */
    fun validate(provider: String, secretId: String, secretKey: String): String? {
        val normalizedProvider = normalizeProvider(provider)
        if (normalizedProvider.length > MAX_PROVIDER_LENGTH) {
            return "provider 过长"
        }
        if (normalizedProvider.any { it.isISOControl() }) {
            return "provider 包含非法控制字符"
        }
        validateSecret("SecretId", secretId, MAX_SECRET_ID_LENGTH)?.let { return it }
        validateSecret("SecretKey", secretKey, MAX_SECRET_KEY_LENGTH)?.let { return it }
        return null
    }

    /** provider 留空时回落到默认腾讯云，兼容只填密钥的客户端。 */
    fun normalizeProvider(provider: String): String =
        provider.trim().ifEmpty { AsrConfig.DEFAULT_PROVIDER }

    private fun validateSecret(label: String, value: String, maxLength: Int): String? {
        if (value.trim().length > maxLength) {
            return "$label 过长"
        }
        if (value.any { it.isISOControl() }) {
            return "$label 包含非法控制字符"
        }
        return null
    }
}
