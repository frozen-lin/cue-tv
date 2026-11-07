package com.ohmytv.core.search

/**
 * 搜索结果脱敏。
 *
 * 影视仓的播放地址包含运行时凭证，任何进入网页或日志的文本都必须先经过这里。
 */
object SensitiveTextRedactor {
    private val URL_PATTERN = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
    private val M3U8_PATTERN = Regex("\\S*\\.m3u8\\S*", RegexOption.IGNORE_CASE)
    private val TOKEN_PATTERN = Regex("token=[^&\\s]+", RegexOption.IGNORE_CASE)
    private val PLAY_URL_PATTERN = Regex("(播放地址|tvPlayUrl)[:：]?\\s*\\S*", RegexOption.IGNORE_CASE)
    private const val PLACEHOLDER = "[地址已隐藏]"

    fun redact(text: String?): String? {
        if (text.isNullOrBlank()) {
            return text
        }
        var result = URL_PATTERN.replace(text, PLACEHOLDER)
        result = M3U8_PATTERN.replace(result, PLACEHOLDER)
        result = TOKEN_PATTERN.replace(result, "token=[已隐藏]")
        result = PLAY_URL_PATTERN.replace(result, PLACEHOLDER)
        return result
    }
}
