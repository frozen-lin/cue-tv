package com.ohmytv.core.search

/** 搜索结果的结构化错误码，供网页和日志使用。 */
enum class SearchErrorCode {
    /** 关键词为空、过长或包含控制字符。 */
    INVALID_KEYWORD,

    /** 远程搜索接口连接失败，例如端口未监听。 */
    REMOTE_UNAVAILABLE,

    /** 远程搜索接口读取超时。 */
    REMOTE_TIMEOUT,

    /** 远程接口返回非 2xx 或响应体不是 ok。 */
    REMOTE_REJECTED,

    /** 远程接口已接受请求，但没有在时限内出现搜索结果页。 */
    REMOTE_UI_TIMEOUT,

    /** 远程和界面搜索都没有找到结果。 */
    EMPTY_RESULT,

    /** 没有可用的控制通道，无法回退到界面搜索。 */
    DEVICE_UNAVAILABLE,

    /** 界面搜索导航失败，例如找不到输入框或搜索按钮。 */
    UI_FALLBACK_FAILED,
}

/** 搜索结果来源。 */
enum class SearchSource {
    NONE,
    REMOTE,
    UI,
}

/** 单张搜索结果卡片，只包含脱敏后的展示字段。 */
data class SearchCard(
    val title: String,
    val source: String? = null,
    val note: String? = null,
    val nodeId: String? = null,
)

/** 影视仓搜索接口的结构化结果。 */
data class SearchOutcome(
    val success: Boolean,
    val message: String? = null,
    val suggestion: String? = null,
    val errorCode: SearchErrorCode? = null,
    val resultCount: Int? = null,
    val totalSources: Int? = null,
    val cards: List<SearchCard> = emptyList(),
    val fallbackUsed: Boolean = false,
    val source: SearchSource = SearchSource.NONE,
)

/** 搜索适配器抽象：远程接口优先，UI 搜索兜底。 */
interface SearchGateway {
    suspend fun search(keyword: String): SearchOutcome
}
