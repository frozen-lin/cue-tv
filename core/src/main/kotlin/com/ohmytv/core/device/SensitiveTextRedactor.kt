package com.ohmytv.core.device

/**
 * 隐藏界面文本中可能出现的播放地址和运行时凭证。
 *
 * 通用 URL、令牌等框架级模式留在本对象；应用专属字段名由
 * [SensitiveFieldRegistry] 承载，宿主装配时通过 [installFieldRegistry] 注入。
 * 只做文本替换，不记录原文；调用方不得把替换前的值写入日志。
 */
object SensitiveTextRedactor {
    const val MASK: String = "[已隐藏]"

    @Volatile
    private var fieldRegistry: SensitiveFieldRegistry = SensitiveFieldRegistry.EMPTY

    /**
     * 注入激活插件贡献的字段级敏感模式。
     *
     * AgentMemory、AgentPrompts 等静态调用点由 AgentLoop 统一构造，无法逐一传参；
     * 运行期为单插件进程，因此注册表在装配时安装一次即可。
     */
    fun installFieldRegistry(registry: SensitiveFieldRegistry) {
        fieldRegistry = registry
    }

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

    fun redact(text: String?): String? {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return null
        }
        if (PLAY_URL_LABEL.containsMatchIn(trimmed)) {
            return MASK
        }
        var result = fieldRegistry.redactBareFields(trimmed)
        result = URL_PATTERN.replace(result, MASK)
        result = M3U8_PATTERN.replace(result, MASK)
        result = BEARER_PATTERN.replace(result, MASK)
        result = JWT_PATTERN.replace(result, MASK)
        result = API_KEY_PATTERN.replace(result, MASK)
        result = CHINESE_TOKEN_LABEL.replace(result, MASK)
        result = CREDENTIAL_PATTERN.replace(result, MASK)
        return result
    }

    /** 资源 ID 本身就是敏感字段时，整段文本都不返回。 */
    fun redactNodeText(text: String?, resourceId: String?): String? {
        if (fieldRegistry.matchesResourceId(resourceId)) {
            return if (text.isNullOrBlank()) null else MASK
        }
        return redact(text)
    }
}
