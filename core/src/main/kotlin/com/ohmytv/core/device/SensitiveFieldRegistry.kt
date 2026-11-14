package com.ohmytv.core.device

/**
 * 插件贡献的字段级敏感模式。
 *
 * 通用层只保留 URL、令牌等框架级模式（见 [SensitiveTextRedactor]）；
 * 具体应用暴露的播放地址字段由插件声明，避免通用层硬编码某个应用的资源 ID。
 */
class SensitiveFieldRegistry(
    private val resourceIdPatterns: List<Regex> = emptyList(),
    private val bareFieldPatterns: List<Regex> = emptyList(),
) {
    /** 资源 ID 本身就是敏感字段时，整段文本都不返回。 */
    fun matchesResourceId(resourceId: String?): Boolean =
        !resourceId.isNullOrBlank() && resourceIdPatterns.any { it.containsMatchIn(resourceId) }

    /** 裸字段名出现在文本中时，把字段名和取值一起替换为掩码。 */
    fun redactBareFields(text: String): String =
        bareFieldPatterns.fold(text) { acc, pattern -> pattern.replace(acc, SensitiveTextRedactor.MASK) }

    companion object {
        /** 未注入插件时的空注册表；字段级模式为空，通用模式仍然生效。 */
        val EMPTY: SensitiveFieldRegistry = SensitiveFieldRegistry()

        /** 由插件声明构造注册表。 */
        fun of(patterns: SensitiveFieldPatterns): SensitiveFieldRegistry =
            SensitiveFieldRegistry(
                resourceIdPatterns = patterns.resourceIdPatterns,
                bareFieldPatterns = patterns.bareFieldPatterns,
            )
    }
}

/** 插件声明的字段级敏感模式集合。 */
data class SensitiveFieldPatterns(
    val resourceIdPatterns: List<Regex> = emptyList(),
    val bareFieldPatterns: List<Regex> = emptyList(),
) {
    companion object {
        val EMPTY: SensitiveFieldPatterns = SensitiveFieldPatterns()
    }
}
