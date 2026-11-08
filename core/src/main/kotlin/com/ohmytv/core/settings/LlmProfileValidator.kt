package com.ohmytv.core.settings

/** 档案校验失败；消息可直接展示，不包含 API Key 明文。 */
class LlmProfileValidationException(message: String) : IllegalArgumentException(message)

/** 解析后的档案及 Key 复用冲突标记。 */
data class ResolvedLlmProfile(
    val profile: LlmProfile,
    val keyHostMismatch: Boolean = false,
) {
    /** 返回配置错误；为空表示可以保存。 */
    fun validationError(): String? = when {
        keyHostMismatch -> "更换端点主机或端口时必须重新填写 API Key"
        else -> LlmProfileValidator.validate(profile)
    }
}

/**
 * 档案校验。
 *
 * 与旧版单份配置共用端点、模型和 Key 长度规则，额外要求档案标识和名称。
 */
object LlmProfileValidator {
    const val MAX_PROFILE_ID_LENGTH: Int = 128
    const val MAX_NAME_LENGTH: Int = 100
    const val MAX_PROVIDER_ID_LENGTH: Int = 100

    /** 返回中文错误信息；null 表示通过。 */
    fun validate(profile: LlmProfile): String? {
        val id = profile.id.trim()
        val name = profile.name.trim()
        val providerId = profile.providerId?.trim()
        val endpoint = profile.endpoint.trim()
        val model = profile.model.trim()
        val apiKey = profile.apiKey.trim()
        return when {
            id.isEmpty() -> "档案 ID 不能为空"
            id.length > MAX_PROFILE_ID_LENGTH -> "档案 ID 过长"
            name.isEmpty() -> "档案名称不能为空"
            name.length > MAX_NAME_LENGTH -> "档案名称过长"
            providerId != null && providerId.length > MAX_PROVIDER_ID_LENGTH -> "厂商标识过长"
            else -> {
                LlmSettingsValidator.validateEndpoint(endpoint)?.let { return it }
                LlmSettingsValidator.validateModel(model)?.let { return it }
                LlmSettingsValidator.validateApiKey(apiKey)?.let { return it }
                if (apiKey.isEmpty() && !LlmEndpoint.isLocal(endpoint)) {
                    "云端端点必须填写 API Key"
                } else {
                    null
                }
            }
        }
    }
}

/**
 * 档案 Key 复用规则。
 *
 * 只有同一 scheme/host/port 下留空 Key 才沿用旧 Key；
 * 端点 authority 变化时必须重新填写，本地端点则直接丢弃旧 Key。
 */
object LlmProfileResolver {

    fun resolve(requested: LlmProfile, existing: LlmProfile?): ResolvedLlmProfile {
        val endpoint = requested.endpoint.trim()
        val requestedKey = requested.apiKey.trim()
        val savedKey = existing?.apiKey?.trim().orEmpty()
        val sameAuthority = existing != null &&
            LlmEndpoint.sameAuthority(existing.endpoint, endpoint)
        val localEndpoint = LlmEndpoint.isLocal(endpoint)
        val resolvedKey = when {
            requestedKey.isNotEmpty() -> requestedKey
            sameAuthority -> savedKey
            else -> ""
        }
        val keyHostMismatch = requestedKey.isEmpty() &&
            savedKey.isNotEmpty() &&
            !sameAuthority &&
            !localEndpoint
        return ResolvedLlmProfile(
            profile = requested.copy(
                id = requested.id.trim(),
                name = requested.name.trim(),
                providerId = requested.providerId?.trim(),
                endpoint = endpoint,
                apiKey = resolvedKey,
                model = requested.model.trim(),
            ),
            keyHostMismatch = keyHostMismatch,
        )
    }
}
