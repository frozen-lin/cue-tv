package com.ohmytv.server.commands

import com.ohmytv.core.agent.AgentAnswer
import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationGate
import com.ohmytv.core.agent.AgentConfirmationRequest
import com.ohmytv.core.agent.AgentQuestionGate
import com.ohmytv.core.agent.AgentQuestionRequest
import com.ohmytv.protocol.ServerMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * 通过 `confirm_request` 等待手机确认的挂起门。
 *
 * [send] 返回 false 表示发起任务的连接已不在：确认请求随连接失效，按拒绝收尾，
 * 不等超时——那条连接已经收不到 confirm，也没有别的连接能替它批准。
 * 超时或连接断开时默认拒绝。
 */
internal class DeferredConfirmationGate(
    private val send: suspend (ServerMessage) -> Boolean,
    private val timeoutMs: Long,
) : AgentConfirmationGate {
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    override suspend fun requestConfirmation(request: AgentConfirmationRequest): Boolean =
        requestDecision(request) == AgentConfirmationDecision.APPROVED

    override suspend fun requestDecision(
        request: AgentConfirmationRequest,
    ): AgentConfirmationDecision {
        val deferred = CompletableDeferred<Boolean>()
        pending[request.id] = deferred
        return try {
            val delivered = send(
                ServerMessage.ConfirmRequest(
                    id = request.id,
                    action = request.action,
                    reason = request.reason,
                ),
            )
            if (!delivered) {
                AgentConfirmationDecision.DENIED
            } else {
                when (withTimeoutOrNull(timeoutMs) { deferred.await() }) {
                    null -> AgentConfirmationDecision.TIMEOUT
                    true -> AgentConfirmationDecision.APPROVED
                    false -> AgentConfirmationDecision.DENIED
                }
            }
        } finally {
            pending.remove(request.id)
        }
    }

    /** 返回 false 表示没有匹配的待确认项。 */
    fun resolve(id: String, approved: Boolean): Boolean {
        val deferred = pending[id] ?: return false
        return deferred.complete(approved)
    }

    /** 发起连接已断开：所有待确认项按拒绝收尾，返回作废的条数。 */
    fun abortPending(): Int {
        var aborted = 0
        pending.values.forEach { deferred ->
            if (deferred.complete(false)) {
                aborted++
            }
        }
        return aborted
    }
}

/**
 * 在确认门返回后把最终结果回传网页。
 *
 * 只有这里负责发送 `confirm_result`，避免本地确认层和手机确认同时返回时重复推送。
 */
internal class ReportingConfirmationGate(
    private val delegate: AgentConfirmationGate,
    private val onDecision: suspend (AgentConfirmationRequest, AgentConfirmationDecision) -> Unit,
) : AgentConfirmationGate {

    override suspend fun requestConfirmation(request: AgentConfirmationRequest): Boolean =
        requestDecision(request) == AgentConfirmationDecision.APPROVED

    override suspend fun requestDecision(
        request: AgentConfirmationRequest,
    ): AgentConfirmationDecision {
        val decision = delegate.requestDecision(request)
        onDecision(request, decision)
        return decision
    }
}

/**
 * 通过 `question_request` 暂停任务等待用户回答。
 * 超时或连接断开时返回 [AgentAnswer.Timeout]，由 Agent 转成结构化错误。
 */
internal class DeferredQuestionGate(
    private val send: suspend (ServerMessage) -> Unit,
    private val timeoutMs: Long,
) : AgentQuestionGate {
    private val pending = ConcurrentHashMap<String, CompletableDeferred<String>>()

    override suspend fun ask(request: AgentQuestionRequest): AgentAnswer {
        val deferred = CompletableDeferred<String>()
        pending[request.id] = deferred
        return try {
            send(
                ServerMessage.QuestionRequest(
                    id = request.id,
                    question = request.question,
                    defaultValue = request.defaultValue,
                ),
            )
            when (val answer = withTimeoutOrNull(timeoutMs) { deferred.await() }) {
                null -> AgentAnswer.Timeout
                else -> AgentAnswer.Answered(answer)
            }
        } finally {
            pending.remove(request.id)
        }
    }

    /** 返回 false 表示没有匹配的待回答提问。 */
    fun resolve(id: String, answer: String): Boolean {
        val deferred = pending[id] ?: return false
        return deferred.complete(answer)
    }
}
