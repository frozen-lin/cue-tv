package com.ohmytv.core.agent

import com.ohmytv.core.llm.LlmErrorCode
import com.ohmytv.core.llm.LlmException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AgentPlannerTest {

    @Test
    fun `JSON 规划会解析思考已完成和计划`() = runTest {
        val llm = QueueLlm(
            textResponse(
                """{"thought":"先打开应用","completed":["已启动"],"plan":["搜索庆余年","播放第一集"]}""",
            ),
        )
        val planner = AgentPlanner(llm, agentConfig(), enabled = true)

        val plan = planner.plan(task(), AgentState())

        assertEquals("先打开应用", plan.thought)
        assertEquals(listOf("已启动"), plan.completed)
        assertEquals(listOf("搜索庆余年", "播放第一集"), plan.plan)
    }

    @Test
    fun `纯文本分节计划会去掉编号`() = runTest {
        val llm = QueueLlm(
            textResponse(
                """
                ### Thought ###
                先启动应用
                ### Historical Operations ###
                - 已打开桌面
                ### Plan ###
                1. 搜索庆余年
                2. 播放第一集
                """.trimIndent(),
            ),
        )
        val planner = AgentPlanner(llm, agentConfig(), enabled = true)

        val plan = planner.plan(task(), AgentState())

        assertEquals("先启动应用", plan.thought)
        assertEquals(listOf("已打开桌面"), plan.completed)
        assertEquals(listOf("搜索庆余年", "播放第一集"), plan.plan)
    }

    @Test
    fun `关闭规划时直接使用用户指令`() = runTest {
        val llm = QueueLlm()
        val planner = AgentPlanner(llm, agentConfig(), enabled = false)

        val plan = planner.plan(task(instruction = "暂停播放"), AgentState())

        assertEquals(listOf("暂停播放"), plan.plan)
        assertTrue(llm.requests.isEmpty())
    }

    @Test
    fun `无法解析时沿用当前计划`() = runTest {
        val llm = QueueLlm(textResponse("我不知道下一步做什么"))
        val planner = AgentPlanner(llm, agentConfig(), enabled = true)
        val state = AgentState(plan = listOf("原计划"))

        val plan = planner.plan(task(), state)

        assertEquals(listOf("原计划"), plan.plan)
    }

    @Test
    fun `thought 为非字符串时安全降级`() = runTest {
        val llm = QueueLlm(textResponse("""{"thought":{"x":1},"plan":["搜索庆余年"]}"""))
        val planner = AgentPlanner(llm, agentConfig(), enabled = true)

        val plan = planner.plan(task(), AgentState())

        assertEquals(null, plan.thought)
        assertEquals(listOf("搜索庆余年"), plan.plan)
    }

    @Test
    fun `LLM 错误会向上传播`() = runTest {
        val llm = ThrowingLlm(LlmException(LlmErrorCode.UNAUTHORIZED, "认证失败"))
        val planner = AgentPlanner(llm, agentConfig(), enabled = true)

        val error = assertFailsWith<LlmException> {
            planner.plan(task(), AgentState())
        }
        assertEquals(LlmErrorCode.UNAUTHORIZED, error.errorCode)
    }
}
