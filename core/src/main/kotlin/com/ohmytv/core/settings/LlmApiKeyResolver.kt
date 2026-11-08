package com.ohmytv.core.settings

/** API Key 复用解析结果。 */
data class ResolvedApiKey(
    val apiKey: String,
    val hostMismatch: Boolean,
)

/**
 * 统一的 API Key 复用规则。
 *
 * 留空时只允许沿用同一 scheme/host/port 下已保存的 Key；
 * 端点 authority 变化时拒绝复用，本地端点则直接丢弃旧 Key。
 */
object LlmApiKeyResolver {

    fun resolve(
        requestedKey: String,
        savedKey: String,
        existingEndpoint: String?,
        newEndpoint: String,
    ): ResolvedApiKey {
        val requested = requestedKey.trim()
        val saved = savedKey.trim()
        val sameAuthority = existingEndpoint != null &&
            LlmEndpoint.sameAuthority(existingEndpoint, newEndpoint)
        val localEndpoint = LlmEndpoint.isLocal(newEndpoint)
        val apiKey = when {
            requested.isNotEmpty() -> requested
            sameAuthority -> saved
            else -> ""
        }
        val hostMismatch = requested.isEmpty() &&
            saved.isNotEmpty() &&
            !sameAuthority &&
            !localEndpoint
        return ResolvedApiKey(apiKey = apiKey, hostMismatch = hostMismatch)
    }
}
