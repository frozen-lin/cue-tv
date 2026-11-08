package com.ohmytv.core.settings

import java.net.URI

/**
 * 一份命名的 LLM 配置档案。
 *
 * API Key 只保存在加密存储中；对外展示必须使用 [maskedApiKey] 或 [toSummary]。
 * 同一时间只有一份档案生效，生效关系由仓库维护。
 */
data class LlmProfile(
    val id: String,
    val name: String,
    val providerId: String? = null,
    val endpoint: String,
    val apiKey: String,
    val model: String,
) {
    /** 本地端点允许空 Key；云端端点必须填写。 */
    fun isComplete(): Boolean =
        endpoint.isNotBlank() &&
            model.isNotBlank() &&
            (apiKey.isNotBlank() || LlmEndpoint.isLocal(endpoint))

    fun maskedApiKey(): String = LlmSettings.maskApiKey(apiKey)

    fun toLlmSettings(): LlmSettings = LlmSettings(
        baseUrl = endpoint,
        apiKey = apiKey,
        model = model,
    )

    /** 生成对外摘要，不包含 API Key 明文。 */
    fun toSummary(isActive: Boolean): LlmProfileSummary {
        val masked = maskedApiKey()
        return LlmProfileSummary(
            id = id,
            name = name,
            providerId = providerId,
            endpoint = endpoint,
            model = model,
            maskedApiKey = masked.takeIf { it.isNotEmpty() },
            hasApiKey = apiKey.isNotBlank(),
            active = isActive,
            configured = isComplete(),
        )
    }

    /** 避免 data class 默认 toString 把 API Key 明文带进日志或异常信息。 */
    override fun toString(): String =
        "LlmProfile(id=$id, name=$name, providerId=$providerId, " +
            "endpoint=$endpoint, apiKey=${maskedApiKey()}, model=$model)"
}

/** 面向网页和设置页的档案摘要，不包含 API Key 明文。 */
data class LlmProfileSummary(
    val id: String,
    val name: String,
    val providerId: String? = null,
    val endpoint: String,
    val model: String,
    val maskedApiKey: String? = null,
    val hasApiKey: Boolean = false,
    val active: Boolean = false,
    val configured: Boolean = false,
)

/** 端点 authority：scheme、host 和实际端口。 */
data class EndpointAuthority(
    val scheme: String,
    val host: String,
    val port: Int,
)

/**
 * OpenAI 兼容端点的解析与本地判定。
 *
 * 本地端点指局域网或本机地址，允许不填 API Key；云端端点必须使用 Key。
 */
object LlmEndpoint {

    /** 解析 scheme、host 和实际端口；端口按 scheme 补全默认值。 */
    fun authority(url: String): EndpointAuthority? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.takeIf { it.isNotBlank() }?.lowercase() ?: return null
        val port = when {
            uri.port != -1 -> uri.port
            scheme == "https" -> 443
            scheme == "http" -> 80
            else -> return null
        }
        return if (port in 1..65535) EndpointAuthority(scheme, host, port) else null
    }

    /** 比较 scheme、host 和端口；路径可以变化。 */
    fun sameAuthority(first: String, second: String): Boolean {
        val firstAuthority = authority(first) ?: return false
        val secondAuthority = authority(second) ?: return false
        return firstAuthority == secondAuthority
    }

    /** 判断端点是否指向局域网或本机。 */
    fun isLocal(url: String): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return false
        return isLocalHost(host)
    }

    /** 主机名是否属于本机或局域网；同时用于 HTTP 明文地址校验。 */
    fun isLocalHost(rawHost: String): Boolean {
        val host = rawHost.trim().removeSurrounding("[", "]").lowercase()
        if (host.isEmpty()) {
            return false
        }
        if (host == "localhost" || host.endsWith(".local")) {
            return true
        }
        if (host == "::1" || host == "0:0:0:0:0:0:0:1" || host.startsWith("fe80:")) {
            return true
        }
        val parts = host.split('.')
        if (parts.size != 4) {
            return false
        }
        val numbers = parts.map { it.toIntOrNull() ?: return false }
        if (numbers.any { it !in 0..255 }) {
            return false
        }
        val first = numbers[0]
        val second = numbers[1]
        return first == 10 ||
            first == 127 ||
            (first == 172 && second in 16..31) ||
            (first == 192 && second == 168)
    }
}
