package com.onmytv.testkit

import com.onmytv.core.llm.LlmClient
import com.onmytv.core.llm.LlmRequest
import com.onmytv.core.llm.LlmResponse

/** 按队列返回预设响应的假 LLM，并记录收到的请求。 */
class FakeLlm : LlmClient {
    private val pending = ArrayDeque<LlmResponse>()
    private val received = mutableListOf<LlmRequest>()

    val requests: List<LlmRequest>
        get() = synchronized(received) { received.toList() }

    fun enqueue(vararg responses: LlmResponse) {
        synchronized(pending) { pending.addAll(responses) }
    }

    override suspend fun complete(request: LlmRequest): LlmResponse {
        synchronized(received) { received += request }
        return synchronized(pending) {
            pending.removeFirstOrNull()
                ?: error("FakeLlm 没有剩余响应")
        }
    }
}
