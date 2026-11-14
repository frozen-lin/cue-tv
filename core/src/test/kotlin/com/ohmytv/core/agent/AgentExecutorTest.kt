package com.ohmytv.core.agent

import com.ohmytv.core.agent.tools.AgentToolCatalog
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.LlmErrorCode
import com.ohmytv.core.llm.LlmException
import com.ohmytv.core.llm.LlmRequest
import com.ohmytv.core.llm.LlmResponse
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AgentExecutorTest {

    private val page = observation(node("0.1", text = "搜索", clickable = true))

    @Test
    fun `优先解析 native tool call`() = runTest {
        val llm = QueueLlm(toolResponse("tap", """{"nodeId":"0.1"}"""))
        val executor = AgentExecutor(llm, agentConfig())

        val decision = executor.decide(task(), AgentState(), page, null, AgentToolCatalog.commonSpecs)

        val call = assertIs<AgentDecision.ToolCall>(decision).call
        assertEquals("tap", call.name)
        assertEquals("0.1", call.arguments["nodeId"]?.toString()?.trim('"'))
        assertTrue(llm.requests.first().tools.isNotEmpty())
    }

    @Test
    fun `没有工具调用时解析 JSON 回退`() = runTest {
        val llm = QueueLlm(
            textResponse("""{"tool":"play","arguments":{"keyword":"庆余年","episode":3}}"""),
        )
        val executor = AgentExecutor(llm, agentConfig())

        val decision = executor.decide(task(), AgentState(), page, null, AgentToolCatalog.commonSpecs)

        val call = assertIs<AgentDecision.ToolCall>(decision).call
        assertEquals("play", call.name)
        assertTrue(call.arguments.toString().contains("庆余年"))
    }

    @Test
    fun `模型不支持工具调用时自动改用 JSON 模式`() = runTest {
        val llm = UnsupportedThenJsonLlm()
        val executor = AgentExecutor(llm, agentConfig())

        val decision = executor.decide(task(), AgentState(), page, null, AgentToolCatalog.commonSpecs)

        val call = assertIs<AgentDecision.ToolCall>(decision).call
        assertEquals("observe", call.name)
        assertEquals(2, llm.requests.size)
        assertTrue(llm.requests[0].tools.isNotEmpty())
        assertTrue(llm.requests[1].tools.isEmpty())
    }

    @Test
    fun `无法解析的动作返回 invalid`() = runTest {
        val llm = QueueLlm(textResponse("我不确定该怎么做"))
        val executor = AgentExecutor(llm, agentConfig())

        val decision = executor.decide(task(), AgentState(), page, null, AgentToolCatalog.commonSpecs)

        assertIs<AgentDecision.Invalid>(decision)
    }

    @Test
    fun `支持 MobileAgent 风格的 Action 分节`() = runTest {
        val llm = QueueLlm(
            textResponse(
                "### Thought ###\n点击搜索\n### Action ###\n" +
                    """{"action":"tap","arguments":{"x":10,"y":20}}""",
            ),
        )
        val executor = AgentExecutor(llm, agentConfig())

        val decision = executor.decide(task(), AgentState(), page, null, AgentToolCatalog.commonSpecs)

        val call = assertIs<AgentDecision.ToolCall>(decision).call
        assertEquals("tap", call.name)
        assertTrue(call.arguments.toString().contains("10"))
    }

    @Test
    fun `LLM 超时映射为 TIMEOUT`() = runTest {
        val slow = object : LlmClient {
            override suspend fun complete(request: LlmRequest): LlmResponse {
                delay(5_000)
                return textResponse("{}")
            }
        }
        val executor = AgentExecutor(slow, agentConfig(llmTimeoutMs = 50))

        val error = assertFailsWith<LlmException> {
            executor.decide(task(), AgentState(), page, null, AgentToolCatalog.commonSpecs)
        }

        assertEquals(LlmErrorCode.TIMEOUT, error.errorCode)
    }

    @Test
    fun `没有内容和工具调用时返回 invalid`() = runTest {
        val llm = QueueLlm(
            LlmResponse(message = com.ohmytv.core.llm.LlmMessage(role = "assistant", content = null)),
        )
        val executor = AgentExecutor(llm, agentConfig())

        val decision = executor.decide(task(), AgentState(), page, null, AgentToolCatalog.commonSpecs)

        assertIs<AgentDecision.Invalid>(decision)
    }

    @Test
    fun `工具参数不是对象时使用空参数`() = runTest {
        val llm = QueueLlm(toolResponse("observe", "not-json"))
        val executor = AgentExecutor(llm, agentConfig())

        val decision = executor.decide(task(), AgentState(), page, null, AgentToolCatalog.commonSpecs)

        val call = assertIs<AgentDecision.ToolCall>(decision).call
        assertTrue(call.arguments.isEmpty())
    }

    @Test
    fun `未知格式的 JSON 不会崩溃`() = runTest {
        val llm = QueueLlm(textResponse("""{"foo":"bar"}"""))
        val executor = AgentExecutor(llm, agentConfig())

        val decision = executor.decide(task(), AgentState(), page, null, AgentToolCatalog.commonSpecs)

        assertIs<AgentDecision.Invalid>(decision)
    }

    private class UnsupportedThenJsonLlm : LlmClient {
        val requests = mutableListOf<LlmRequest>()

        override suspend fun complete(request: LlmRequest): LlmResponse {
            requests += request
            if (request.tools.isNotEmpty()) {
                throw LlmException(
                    LlmErrorCode.TOOL_CALL_UNSUPPORTED,
                    "模型不支持工具调用",
                )
            }
            return textResponse("""{"tool":"observe","arguments":{}}""")
        }
    }
}
