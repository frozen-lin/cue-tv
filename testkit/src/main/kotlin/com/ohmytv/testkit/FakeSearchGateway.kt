package com.ohmytv.testkit

import com.ohmytv.core.search.SearchCard
import com.ohmytv.core.search.SearchErrorCode
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.search.SearchOutcome
import com.ohmytv.core.search.SearchSource

/** 按队列返回预设结果的假搜索网关，并记录收到的关键词。 */
class FakeSearchGateway : SearchGateway {
    private val pending = ArrayDeque<SearchOutcome>()
    private val keywords = mutableListOf<String>()

    val searchedKeywords: List<String>
        get() = synchronized(keywords) { keywords.toList() }

    fun enqueue(vararg outcomes: SearchOutcome) {
        synchronized(pending) { pending.addAll(outcomes) }
    }

    fun enqueueSuccess(
        resultCount: Int,
        totalSources: Int? = null,
        cards: List<SearchCard> = emptyList(),
        source: SearchSource = SearchSource.REMOTE,
    ) {
        enqueue(
            SearchOutcome(
                success = true,
                resultCount = resultCount,
                totalSources = totalSources,
                cards = cards,
                source = source,
            ),
        )
    }

    fun enqueueEmpty() {
        enqueue(
            SearchOutcome(
                success = false,
                message = "未找到相关结果",
                errorCode = SearchErrorCode.EMPTY_RESULT,
                source = SearchSource.NONE,
            ),
        )
    }

    fun enqueueFailure(
        errorCode: SearchErrorCode,
        message: String,
        suggestion: String? = null,
    ) {
        enqueue(
            SearchOutcome(
                success = false,
                message = message,
                suggestion = suggestion,
                errorCode = errorCode,
                source = SearchSource.NONE,
            ),
        )
    }

    override suspend fun search(keyword: String): SearchOutcome {
        synchronized(keywords) { keywords += keyword }
        return synchronized(pending) {
            pending.removeFirstOrNull()
                ?: SearchOutcome(success = true)
        }
    }
}
