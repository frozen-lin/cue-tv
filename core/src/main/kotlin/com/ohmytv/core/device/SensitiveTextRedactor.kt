package com.ohmytv.core.device

/**
 * 隐藏界面文本中可能出现的播放地址和运行时凭证。
 *
 * 只做文本替换，不记录原文；调用方不得把替换前的值写入日志。
 */
object SensitiveTextRedactor {
    const val MASK: String = "[已隐藏]"

    private val URL_PATTERN = Regex("(?i)https?://\\S+")
    private val PLAY_URL_LABEL = Regex("播放地址")
    private val M3U8_PATTERN = Regex("(?i)\\S*m3u8\\S*")
    private val CREDENTIAL_PATTERN = Regex(
        "(?i)(pairing_token|session_token|refresh_token|access_token|" +
            "api_key|apikey|authorization|token|secret|password)\\s*[=:]\\s*\\S+",
    )
    private val CHINESE_TOKEN_LABEL = Regex(
        "(配对令牌|会话令牌|配对码|会话凭证)\\s*[=:：]?\\s*\\S+",
    )
    private val BEARER_PATTERN = Regex("(?i)\\bbearer\\s+[A-Za-z0-9._~+/=-]+")
    private val JWT_PATTERN = Regex("\\beyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\b")
    private val API_KEY_PATTERN = Regex("(?i)\\bsk-[A-Za-z0-9_-]{8,}")
    private val PLAY_URL_RESOURCE = Regex("(?i)tvPlayUrl")
    private val BARE_PLAY_URL_FIELD = Regex("(?i)tvPlayUrl\\s*[=:：]?\\s*\\S*")

    fun redact(text: String?): String? {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return null
        }
        if (PLAY_URL_LABEL.containsMatchIn(trimmed)) {
            return MASK
        }
        var result = trimmed
        result = BARE_PLAY_URL_FIELD.replace(result, MASK)
        result = URL_PATTERN.replace(result, MASK)
        result = M3U8_PATTERN.replace(result, MASK)
        result = BEARER_PATTERN.replace(result, MASK)
        result = JWT_PATTERN.replace(result, MASK)
        result = API_KEY_PATTERN.replace(result, MASK)
        result = CHINESE_TOKEN_LABEL.replace(result, MASK)
        result = CREDENTIAL_PATTERN.replace(result, MASK)
        return result
    }

    /** 资源 ID 本身就是播放地址字段时，整段文本都不返回。 */
    fun redactNodeText(text: String?, resourceId: String?): String? {
        if (resourceId != null && PLAY_URL_RESOURCE.containsMatchIn(resourceId)) {
            return if (text.isNullOrBlank()) null else MASK
        }
        return redact(text)
    }
}
