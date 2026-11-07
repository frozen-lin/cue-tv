package com.ohmytv.core.agent

import com.ohmytv.core.llm.LlmErrorCode
import com.ohmytv.core.llm.LlmException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AgentNotetakerTest {

    private val page = observation(node("0.0", text = "庆余年 第 3 集"))
    private val toolResult = AgentToolResult("play", success = true, summary = "已播放")
    private val state = AgentState(importantNotes = listOf("旧笔记"))

    @Test
    fun `关闭笔记时直接返回旧笔记`() = runTest {
        val notetaker = AgentNotetaker(enabled = false)

        val notes = notetaker.take(task(), state, page, toolResult)

        assertEquals(listOf("旧笔记"), notes)
    }

    @Test
    fun `JSON 笔记会与旧笔记合并并去重`() = runTest {
        val llm = QueueLlm(
            textResponse("""{"notes":["旧笔记","庆余年有第三集"]}"""),
        )
        val notetaker = AgentNotetaker(llm, agentConfig(), enabled = true)

        val notes = notetaker.take(task(), state, page, toolResult)

        assertEquals(listOf("旧笔记", "庆余年有第三集"), notes)
    }

    @Test
    fun `纯文本分节笔记会被解析`() = runTest {
        val llm = QueueLlm(
            textResponse("### Important Notes ###\n- 当前在详情页\n- 有第三集"),
        )
        val notetaker = AgentNotetaker(llm, agentConfig(), enabled = true)

        val notes = notetaker.take(task(), state, page, toolResult)

        assertTrue(notes.contains("当前在详情页"))
        assertTrue(notes.contains("有第三集"))
    }

    @Test
    fun `None 不产生新笔记`() = runTest {
        val llm = QueueLlm(textResponse("### Important Notes ###\nNone"))
        val notetaker = AgentNotetaker(llm, agentConfig(), enabled = true)

        val notes = notetaker.take(task(), state, page, toolResult)

        assertEquals(listOf("旧笔记"), notes)
    }

    @Test
    fun `LLM 失败时保留旧笔记`() = runTest {
        val notetaker = AgentNotetaker(
            ThrowingLlm(LlmException(LlmErrorCode.BAD_RESPONSE, "失败")),
            agentConfig(),
            enabled = true,
        )

        val notes = notetaker.take(task(), state, page, toolResult)

        assertEquals(listOf("旧笔记"), notes)
    }

    @Test
    fun `笔记会隐藏敏感凭证`() = runTest {
        val llm = QueueLlm(textResponse("""{"notes":["token=abc123"]}"""))
        val notetaker = AgentNotetaker(llm, agentConfig(), enabled = true)

        val notes = notetaker.take(task(), state, page, toolResult)

        assertFalse(notes.any { it.contains("abc123") })
    }

    @Test
    fun `笔记数量按上限裁剪`() = runTest {
        val llm = QueueLlm(textResponse("""{"notes":["一","二","三"]}"""))
        val notetaker = AgentNotetaker(
            llm,
            AgentConfig(maxNotes = 2),
            enabled = true,
        )

        val notes = notetaker.take(task(), AgentState(), page, toolResult)

        assertEquals(listOf("二", "三"), notes)
    }

    @Test
    fun `笔记 LLM 超时保留旧笔记`() = runTest {
        val slow = object : com.ohmytv.core.llm.LlmClient {
            override suspend fun complete(
                request: com.ohmytv.core.llm.LlmRequest,
            ): com.ohmytv.core.llm.LlmResponse {
                kotlinx.coroutines.delay(5_000)
                return textResponse("{}")
            }
        }
        val notetaker = AgentNotetaker(slow, agentConfig(llmTimeoutMs = 50L), enabled = true)

        val notes = notetaker.take(task(), state, page, toolResult)

        assertEquals(listOf("旧笔记"), notes)
    }

    @Test
    fun `笔记数组中的非字符串元素会被跳过`() = runTest {
        val llm = QueueLlm(textResponse("""{"notes":[{"x":1},"有效笔记"]}"""))
        val notetaker = AgentNotetaker(llm, agentConfig(), enabled = true)

        val notes = notetaker.take(task(), AgentState(), page, toolResult)

        assertEquals(listOf("有效笔记"), notes)
    }
}
