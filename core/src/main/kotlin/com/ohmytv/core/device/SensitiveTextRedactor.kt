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
        "(?i)(access_token|token|secret|password|api_key|apikey|authorization)\\s*[=:]\\s*\\S+",
    )
    private val PLAY_URL_RESOURCE = Regex("(?i)tvPlayUrl")
    // 裸 Key（没有 api_key= 标签）也可能出现在设置页或日志片段中。
    private val BARE_API_KEY_PATTERN = Regex("\\b(sk|rk|pk)-[A-Za-z0-9_-]{8,}\\b")

    fun redact(text: String?): String? {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return null
        }
        if (PLAY_URL_LABEL.containsMatchIn(trimmed)) {
            return MASK
        }
        var result = trimmed
        result = URL_PATTERN.replace(result, MASK)
        result = M3U8_PATTERN.replace(result, MASK)
        result = CREDENTIAL_PATTERN.replace(result, MASK)
        result = BARE_API_KEY_PATTERN.replace(result, MASK)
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
