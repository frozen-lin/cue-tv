package com.ohmytv.core.search

/** 影视仓远程搜索接口的结果。 */
data class SearchOutcome(
    val success: Boolean,
    val message: String? = null,
)

/** 搜索适配器抽象：远程接口优先，UI 搜索兜底。 */
interface SearchGateway {
    suspend fun search(keyword: String): SearchOutcome
}
