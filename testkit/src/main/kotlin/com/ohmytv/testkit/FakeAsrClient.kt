package com.ohmytv.testkit

import com.ohmytv.core.asr.AsrClient
import com.ohmytv.core.asr.AsrErrorCode
import com.ohmytv.core.asr.AsrException
import com.ohmytv.core.asr.AsrRequest
import com.ohmytv.core.asr.AsrResult

/** 按队列返回预设识别结果或错误的假 ASR 客户端，并记录收到的音频。 */
class FakeAsrClient : AsrClient {
    private val pending = ArrayDeque<Any>()

    private val received = mutableListOf<AsrRequest>()

    val requests: List<AsrRequest>
        get() = synchronized(received) { received.toList() }

    fun enqueue(vararg results: AsrResult) {
        synchronized(pending) { pending.addAll(results) }
    }

    fun failWith(errorCode: AsrErrorCode, message: String = "假 ASR 失败") {
        synchronized(pending) { pending.add(AsrException(errorCode, message)) }
    }

    override suspend fun recognize(request: AsrRequest): AsrResult {
        synchronized(received) { received += request }
        return when (val next = synchronized(pending) { pending.removeFirstOrNull() }) {
            is AsrResult -> next
            is AsrException -> throw next
            null -> error("FakeAsrClient 没有剩余响应")
            else -> error("FakeAsrClient 队列内容不合法")
        }
    }
}
