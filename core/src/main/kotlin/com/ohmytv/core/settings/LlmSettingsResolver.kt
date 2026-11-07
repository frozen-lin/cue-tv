package com.ohmytv.core.settings

import java.net.URI

/** 补全后的 LLM 配置及校验错误。 */
data class ResolvedLlmSettings(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val keyHostMismatch: Boolean = false,
) {
    /** 返回配置错误；为空表示可以保存。 */
    fun validationError(): String? = when {
        keyHostMismatch -> "更换 base_url 主机或端口时必须重新填写 API Key"
        else -> LlmSettingsValidator.validate(baseUrl, apiKey, model)
    }

    fun requireSettings(): LlmSettings = LlmSettings(
        baseUrl = baseUrl,
        apiKey = apiKey,
        model = model,
    )
}

/**
 * 手机网页与电视设置页共用的配置解析。
 *
 * API Key 留空时只允许沿用同一 scheme/host/port 下已保存的 Key，
 * 防止把旧 Key 发往新的 base_url 主机。
 */
object LlmSettingsResolver {

    fun resolve(
        baseUrl: String,
        apiKey: String,
        model: String,
        existing: LlmSettings?,
    ): ResolvedLlmSettings {
        val trimmedBaseUrl = baseUrl.trim()
        val trimmedModel = model.trim()
        val requestedKey = apiKey.trim()
        val savedKey = existing?.apiKey?.trim().orEmpty()
        val sameAuthority = existing != null &&
            sameEndpointAuthority(existing.baseUrl, trimmedBaseUrl)
        val resolvedKey = when {
            requestedKey.isNotEmpty() -> requestedKey
            sameAuthority -> savedKey
            else -> ""
        }
        val keyHostMismatch = requestedKey.isEmpty() &&
            savedKey.isNotEmpty() &&
            !sameAuthority
        return ResolvedLlmSettings(
            baseUrl = trimmedBaseUrl,
            apiKey = resolvedKey,
            model = trimmedModel,
            keyHostMismatch = keyHostMismatch,
        )
    }

    /** 比较 scheme、host 和实际端口；路径可以变化。 */
    fun sameEndpointAuthority(first: String, second: String): Boolean {
        val firstAuthority = endpointAuthority(first) ?: return false
        val secondAuthority = endpointAuthority(second) ?: return false
        return firstAuthority == secondAuthority
    }

    private fun endpointAuthority(url: String): Triple<String, String, Int>? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val port = when {
            uri.port != -1 -> uri.port
            scheme == "https" -> 443
            scheme == "http" -> 80
            else -> -1
        }
        return if (port > 0) Triple(scheme, host, port) else null
    }
}
