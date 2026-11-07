package com.ohmytv.server

import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationGate
import com.ohmytv.core.agent.AgentConfirmationRequest
import com.ohmytv.core.agent.AgentErrorCode
import com.ohmytv.core.audit.AuditEventType
import com.ohmytv.core.audit.InMemoryAuditLogger
import com.ohmytv.core.device.ActionResult
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.LlmErrorCode
import com.ohmytv.core.llm.LlmException
import com.ohmytv.core.llm.LlmMessage
import com.ohmytv.core.llm.LlmRequest
import com.ohmytv.core.llm.LlmResponse
import com.ohmytv.core.llm.LlmToolCall
import com.ohmytv.core.playback.PlaybackRequest
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.core.playback.PlaybackRunner
import com.ohmytv.core.playback.PlaybackStep
import com.ohmytv.core.search.SearchCard
import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.DeviceActionNames
import com.ohmytv.protocol.ServerMessage
import com.ohmytv.testkit.DeviceAction
import com.ohmytv.testkit.DeviceScript
import com.ohmytv.testkit.FakeDeviceGateway
import com.ohmytv.testkit.FakeLlm
import com.ohmytv.testkit.FakeSearchGateway
import com.ohmytv.testkit.ScriptedDeviceGateway
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.websocket.close
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

abstract class AgentCommandTestSupport {
    protected suspend fun ApplicationTestBuilder.openAgentSession(
        controller: TvAgentController,
    ): DefaultClientWebSocketSession {
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())
        return ws
    }

    protected suspend fun DefaultClientWebSocketSession.receiveAgent(
        onConfirm: suspend (ServerMessage.ConfirmRequest) -> Unit = {},
    ): List<ServerMessage> = withTimeout(10_000) {
        val messages = mutableListOf<ServerMessage>()
        var done = false
        while (!done) {
            val message = receiveMessage()
            messages += message
            when (message) {
                is ServerMessage.ConfirmRequest -> onConfirm(message)
                is ServerMessage.TaskDone -> done = true
                is ServerMessage.Error -> done = true
                else -> Unit
            }
        }
        messages
    }

    protected fun page(text: String): Observation = Observation(
        packageName = "com.huawei.himovceie",
        nodes = listOf(
            UiNode(
                nodeId = "0.0",
                text = text,
                bounds = Bounds(0, 0, 200, 100),
            ),
        ),
    )

    protected fun paymentPage(): Observation = Observation(
        packageName = "com.huawei.himovceie",
        nodes = listOf(
            UiNode(
                nodeId = "0.1",
                text = "立即购买",
                bounds = Bounds(0, 0, 200, 100),
                clickable = true,
            ),
        ),
    )

    protected fun agentConfig(
        planner: Boolean = false,
        confirmationTimeout: Long = 500L,
        llmTimeout: Long = 5_000L,
        questionTimeout: Long = 120_000L,
    ): TvAgentConfig = TvAgentConfig(
        authTimeoutMillis = 1_000L,
        targetPackageName = "com.huawei.himovceie",
        agentPlannerEnabled = planner,
        agentNotetakerEnabled = false,
        agentMaxSteps = 10,
        agentTimeoutMillis = 30_000L,
        agentLlmTimeoutMillis = llmTimeout,
        agentConfirmationTimeoutMillis = confirmationTimeout,
        agentQuestionTimeoutMillis = questionTimeout,
    )

    protected fun toolResponse(name: String, arguments: String = "{}"): LlmResponse = LlmResponse(
        message = LlmMessage(
            role = "assistant",
            content = "执行 $name",
            toolCalls = listOf(LlmToolCall(id = "call-$name", name = name, argumentsJson = arguments)),
        ),
        finishReason = "tool_calls",
    )

    protected fun textResponse(content: String): LlmResponse = LlmResponse(
        message = LlmMessage(role = "assistant", content = content),
        finishReason = "stop",
    )

    protected class ImmediateDecisionGate(
        private val decision: AgentConfirmationDecision,
    ) : AgentConfirmationGate {
        override suspend fun requestConfirmation(request: AgentConfirmationRequest): Boolean =
            decision == AgentConfirmationDecision.APPROVED

        override suspend fun requestDecision(
            request: AgentConfirmationRequest,
        ): AgentConfirmationDecision = decision
    }

    protected class RecordingRunner(
        private val result: PlaybackResult = playbackSuccess(1),
    ) : PlaybackRunner {
        val requests = mutableListOf<PlaybackRequest>()

        override suspend fun play(
            request: PlaybackRequest,
            isActive: () -> Boolean,
        ): PlaybackResult {
            requests += request
            return result
        }
    }

    protected class SlowLlm(private val delayMs: Long = 5_000L) : LlmClient {
        override suspend fun complete(request: LlmRequest): LlmResponse {
            delay(delayMs)
            return LlmResponse(message = LlmMessage(role = "assistant", content = "{}"))
        }
    }

    protected class FailingLlm(private val code: LlmErrorCode) : LlmClient {
        override suspend fun complete(request: LlmRequest): LlmResponse =
            throw LlmException(code, "LLM 失败")
    }

    protected class UnsupportedThenJsonLlm : LlmClient {
        val requests = mutableListOf<LlmRequest>()

        override suspend fun complete(request: LlmRequest): LlmResponse {
            requests += request
            if (request.tools.isNotEmpty()) {
                throw LlmException(LlmErrorCode.TOOL_CALL_UNSUPPORTED, "不支持工具调用")
            }
            return when (requests.size) {
                2 -> LlmResponse(
                    message = LlmMessage(
                        role = "assistant",
                        content = """{"tool":"observe","arguments":{}}""",
                    ),
                )

                else -> LlmResponse(
                    message = LlmMessage(
                        role = "assistant",
                        content = """{"tool":"finish","arguments":{"success":true,"summary":"完成"}}""",
                    ),
                )
            }
        }
    }
}

internal fun playbackSuccess(episode: Int): PlaybackResult = PlaybackResult(
    success = true,
    step = PlaybackStep.DONE,
    title = "庆余年",
    source = "玩偶哥哥",
    episode = episode,
    mediaState = MediaState(playbackState = PlaybackState.PLAYING),
)
