package com.ohmytv.core.settings

/**
 * LLM 配置。API Key 只保存在加密存储中，展示层必须使用 [maskedApiKey]。
 */
data class LlmSettings(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
) {
    fun isComplete(): Boolean =
        baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank()

    fun maskedApiKey(): String = maskApiKey(apiKey)

    /** 避免 data class 默认 toString 把 API Key 明文带进日志或异常信息。 */
    override fun toString(): String =
        "LlmSettings(baseUrl=$baseUrl, apiKey=${maskedApiKey()}, model=$model)"

    companion object {
        /**
         * 保留可识别的前缀和后四位，中间固定用四个星号。
         * 短 Key 不保留任何原文，避免掩码本身泄露信息。
         */
        fun maskApiKey(raw: String): String {
            val key = raw.trim()
            return when {
                key.isEmpty() -> ""
                key.length <= 4 -> "****"
                key.length <= 8 -> key.take(2) + "****"
                else -> key.take(3) + "****" + key.takeLast(4)
            }
        }
    }
}

/** 面向网页和设置页的配置摘要，不包含 API Key 明文。 */
data class LlmConfigSummary(
    val baseUrl: String? = null,
    val model: String? = null,
    val maskedApiKey: String? = null,
    val hasApiKey: Boolean = false,
    val configured: Boolean = false,
)

/**
 * 配置读写接口。
 *
 * [loadLlmSettings] 仅供运行时构造 LLM 客户端；任何对外响应都必须使用
 * [llmConfigSummary] 生成掩码后的摘要。
 */
interface SettingsRepository {
    fun loadLlmSettings(): LlmSettings?

    fun saveLlmSettings(settings: LlmSettings)

    fun clearLlmSettings()
}

/** LLM 配置的统一校验，server 接口与 TV 设置页共用。 */
object LlmSettingsValidator {
    const val MAX_BASE_URL_LENGTH: Int = 2_048
    const val MAX_MODEL_LENGTH: Int = 200
    const val MAX_API_KEY_LENGTH: Int = 4_096

    /** 返回中文错误信息；null 表示通过。 */
    fun validate(baseUrl: String, apiKey: String, model: String): String? {
        val trimmedBaseUrl = baseUrl.trim()
        val trimmedModel = model.trim()
        val trimmedApiKey = apiKey.trim()
        if (trimmedBaseUrl.isEmpty()) {
            return "base_url 不能为空"
        }
        if (trimmedBaseUrl.length > MAX_BASE_URL_LENGTH) {
            return "base_url 过长"
        }
        validateBaseUrl(trimmedBaseUrl)?.let { return it }
        return when {
            trimmedModel.isEmpty() -> "模型不能为空"
            trimmedModel.length > MAX_MODEL_LENGTH -> "模型名称过长"
            trimmedApiKey.isEmpty() -> "API Key 不能为空"
            trimmedApiKey.length > MAX_API_KEY_LENGTH -> "API Key 过长"
            else -> null
        }
    }

    private fun validateBaseUrl(value: String): String? {
        if (value.any { it.isISOControl() }) {
            return "base_url 包含非法控制字符"
        }
        val uri = runCatching { java.net.URI(value) }.getOrNull()
            ?: return INVALID_BASE_URL_MESSAGE
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return INVALID_BASE_URL_MESSAGE
        }
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return INVALID_BASE_URL_MESSAGE
        if (uri.userInfo != null || uri.query != null || uri.fragment != null) {
            return "base_url 不能包含用户信息、查询参数或片段"
        }
        if (scheme == "http" && !isPrivateOrLoopbackHost(host)) {
            return "公网 base_url 必须使用 https://，HTTP 仅允许局域网或本机地址"
        }
        return null
    }

    private fun isPrivateOrLoopbackHost(host: String): Boolean {
        val lower = host.lowercase()
        if (lower == "localhost" || lower == "::1" || lower == "0:0:0:0:0:0:0:1") {
            return true
        }
        val parts = lower.split('.')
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

    private const val INVALID_BASE_URL_MESSAGE =
        "base_url 必须是合法的 http:// 或 https:// 地址"
}

/** 生成对外展示的配置摘要；仓库为空时返回未配置。 */
fun SettingsRepository?.llmConfigSummary(): LlmConfigSummary {
    val settings = this?.loadLlmSettings() ?: return LlmConfigSummary()
    val masked = LlmSettings.maskApiKey(settings.apiKey)
    return LlmConfigSummary(
        baseUrl = settings.baseUrl.takeIf { it.isNotBlank() },
        model = settings.model.takeIf { it.isNotBlank() },
        maskedApiKey = masked.takeIf { it.isNotEmpty() },
        hasApiKey = settings.apiKey.isNotBlank(),
        configured = settings.isComplete(),
    )
}
