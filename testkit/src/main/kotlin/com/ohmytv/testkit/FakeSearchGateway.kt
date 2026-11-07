package com.ohmytv.testkit

import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.search.SearchOutcome

/** 按队列返回预设结果的假搜索网关，并记录收到的关键词。 */
class FakeSearchGateway : SearchGateway {
    private val pending = ArrayDeque<SearchOutcome>()
    private val keywords = mutableListOf<String>()

    val searchedKeywords: List<String>
        get() = synchronized(keywords) { keywords.toList() }

    fun enqueue(vararg outcomes: SearchOutcome) {
        synchronized(pending) { pending.addAll(outcomes) }
    }

    override suspend fun search(keyword: String): SearchOutcome {
        synchronized(keywords) { keywords += keyword }
        return synchronized(pending) {
            pending.removeFirstOrNull()
                ?: SearchOutcome(success = true)
        }
    }
}
