package com.ohmytv.core.agent

import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.PlaybackState
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgentReflectorTest {

    private val reflector = AgentReflector()

    @Test
    fun `界面变化且动作成功判定为 A`() = runTest {
        val before = observation(node("0.0", text = "首页"))
        val after = observation(node("0.0", text = "搜索结果"))

        val result = reflector.reflect(
            task = task(),
            before = before,
            after = after,
            toolResult = successResult("tap"),
        )

        assertEquals(AgentOutcome.A, result.outcome)
        assertFalse(result.noChange)
        assertNull(result.errorDescription)
    }

    @Test
    fun `界面没有变化判定为 C 并标记无变化`() = runTest {
        val page = observation(node("0.0", text = "首页"))

        val result = reflector.reflect(
            task = task(),
            before = page,
            after = page,
            toolResult = successResult("tap"),
        )

        assertEquals(AgentOutcome.C, result.outcome)
        assertTrue(result.noChange)
        assertEquals("界面没有变化", result.errorDescription)
    }

    @Test
    fun `动作失败判定为 C`() = runTest {
        val before = observation(node("0.0", text = "首页"))
        val after = observation(node("0.0", text = "搜索结果"))

        val result = reflector.reflect(
            task = task(),
            before = before,
            after = after,
            toolResult = AgentToolResult("tap", success = false, summary = "点击失败"),
        )

        assertEquals(AgentOutcome.C, result.outcome)
        assertEquals("点击失败", result.errorDescription)
        assertFalse(result.noChange)
    }

    @Test
    fun `进入错误页面判定为 B`() = runTest {
        val before = observation(node("0.0", text = "详情页"))
        val after = observation(node("0.0", text = "加载失败，请重试"))

        val result = reflector.reflect(
            task = task(),
            before = before,
            after = after,
            toolResult = successResult("tap"),
        )

        assertEquals(AgentOutcome.B, result.outcome)
        assertFalse(result.noChange)
    }

    @Test
    fun `非变更工具界面完全不变时仍累计无变化`() = runTest {
        val page = observation(node("0.0", text = "首页"))

        val result = reflector.reflect(
            task = task(),
            before = page,
            after = page,
            toolResult = successResult("observe"),
        )

        assertEquals(AgentOutcome.A, result.outcome)
        assertTrue(result.noChange)
    }

    @Test
    fun `非变更工具界面变化时不累计无变化`() = runTest {
        val result = reflector.reflect(
            task = task(),
            before = observation(node("0.0", text = "首页")),
            after = observation(node("0.0", text = "搜索结果")),
            toolResult = successResult("observe"),
        )

        assertEquals(AgentOutcome.A, result.outcome)
        assertFalse(result.noChange)
    }

    @Test
    fun `媒体状态变化会改变指纹`() = runTest {
        val page = observation(node("0.0", text = "播放页"))

        val result = reflector.reflect(
            task = task(),
            before = page,
            after = page,
            toolResult = AgentToolResult(
                toolName = "playback_action",
                success = true,
                summary = "已播放",
                mediaState = MediaState(playbackState = PlaybackState.PLAYING),
            ),
            beforeMediaState = MediaState(playbackState = PlaybackState.IDLE),
            afterMediaState = MediaState(playbackState = PlaybackState.PLAYING),
        )

        assertEquals(AgentOutcome.A, result.outcome)
    }

    @Test
    fun `只有音量变化时也算界面有变化`() = runTest {
        val page = observation(node("0.0", text = "播放页"))

        val result = reflector.reflect(
            task = task(),
            before = page,
            after = page,
            toolResult = AgentToolResult(
                toolName = "set_volume",
                success = true,
                summary = "已把媒体音量设置为 30%",
                mediaState = MediaState(volume = 30),
            ),
            beforeMediaState = MediaState(volume = 10),
            afterMediaState = MediaState(volume = 30),
        )

        assertFalse(result.noChange)
    }

    @Test
    fun `动作前后都有错误文本时不重复判定为 B`() = runTest {
        val before = observation(node("0.0", text = "网络错误"))
        val after = observation(node("0.0", text = "网络错误 详情"))

        val result = reflector.reflect(
            task = task(),
            before = before,
            after = after,
            toolResult = successResult("tap"),
        )

        assertEquals(AgentOutcome.A, result.outcome)
    }

    @Test
    fun `LLM 反思开启时使用模型结果`() = runTest {
        val llm = QueueLlm(textResponse("""{"outcome":"B","error":"错误页面"}"""))
        val llmReflector = AgentReflector(llm, agentConfig(), llmEnabled = true)

        val result = llmReflector.reflect(
            task = task(),
            before = observation(node("0.0", text = "首页")),
            after = observation(node("0.0", text = "详情页")),
            toolResult = successResult("tap"),
        )

        assertEquals(AgentOutcome.B, result.outcome)
        assertEquals("错误页面", result.errorDescription)
    }

    @Test
    fun `LLM 反思支持纯文本 Outcome 分节`() = runTest {
        val llm = QueueLlm(textResponse("### Outcome ###\nC\n### Error Description ###\n无变化"))
        val llmReflector = AgentReflector(llm, agentConfig(), llmEnabled = true)

        val result = llmReflector.reflect(
            task = task(),
            before = observation(node("0.0", text = "首页")),
            after = observation(node("0.0", text = "详情页")),
            toolResult = successResult("tap"),
        )

        assertEquals(AgentOutcome.C, result.outcome)
        assertTrue(result.noChange)
    }

    @Test
    fun `LLM 反思失败时回退确定性判断`() = runTest {
        val llmReflector = AgentReflector(
            ThrowingLlm(com.ohmytv.core.llm.LlmException(
                com.ohmytv.core.llm.LlmErrorCode.BAD_RESPONSE,
                "失败",
            )),
            agentConfig(),
            llmEnabled = true,
        )
        val page = observation(node("0.0", text = "首页"))

        val result = llmReflector.reflect(
            task = task(),
            before = page,
            after = page,
            toolResult = successResult("tap"),
        )

        assertEquals(AgentOutcome.C, result.outcome)
        assertTrue(result.noChange)
    }

    @Test
    fun `LLM 反思结果非法时回退确定性判断`() = runTest {
        val llm = QueueLlm(textResponse("我不知道"))
        val llmReflector = AgentReflector(llm, agentConfig(), llmEnabled = true)
        val page = observation(node("0.0", text = "首页"))

        val result = llmReflector.reflect(
            task = task(),
            before = page,
            after = page,
            toolResult = successResult("tap"),
        )

        assertEquals(AgentOutcome.C, result.outcome)
    }

    @Test
    fun `观测错误判定为 C`() = runTest {
        val before = observation(node("0.0", text = "首页"))
        val after = com.ohmytv.core.device.Observation(error = "读取失败")

        val result = reflector.reflect(
            task = task(),
            before = before,
            after = after,
            toolResult = successResult("tap"),
        )

        assertEquals(AgentOutcome.C, result.outcome)
        assertEquals("读取失败", result.errorDescription)
    }

    @Test
    fun `自绘界面读不到节点时不计入无变化`() = runTest {
        val empty = com.ohmytv.core.device.Observation(packageName = "com.ktcp.video")

        val result = reflector.reflect(
            task = task(),
            before = empty,
            after = empty,
            toolResult = successResult("tap"),
        )

        assertEquals(AgentOutcome.A, result.outcome)
        assertFalse(result.noChange)
    }

    @Test
    fun `自绘界面观测失败也不计入无变化`() = runTest {
        val empty = com.ohmytv.core.device.Observation(packageName = "com.ktcp.video")

        val result = reflector.reflect(
            task = task(),
            before = empty,
            after = empty,
            toolResult = AgentToolResult("observe", success = false, summary = "当前界面没有可读的 UI 节点"),
        )

        assertEquals(AgentOutcome.C, result.outcome)
        assertFalse(result.noChange)
    }

    @Test
    fun `自绘界面观测报错但工具成功时判定为 A`() = runTest {
        val empty = com.ohmytv.core.device.Observation(
            packageName = "com.ktcp.video",
            error = com.ohmytv.core.device.UiObservationErrors.NO_ACCESSIBLE_NODES,
        )

        val result = reflector.reflect(
            task = task(),
            before = empty,
            after = empty,
            toolResult = successResult("app_guide"),
        )

        assertEquals(AgentOutcome.A, result.outcome)
        assertFalse(result.noChange)
    }

    private fun successResult(toolName: String): AgentToolResult =
        AgentToolResult(toolName = toolName, success = true, summary = "成功")
}
