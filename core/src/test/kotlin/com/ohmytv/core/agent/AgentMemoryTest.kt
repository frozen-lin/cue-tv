package com.ohmytv.core.agent

import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.PlaybackState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AgentMemoryTest {

    private val config = AgentConfig(maxObservationHistory = 2, maxActionHistory = 3, maxNotes = 2)
    private val memory = AgentMemory(config)

    @Test
    fun `观测超过上限后保留最近两条并压缩更早的观测`() {
        var state = AgentState()
        state = memory.recordObservation(state, observation(node("0.0", text = "第一页")), null)
        state = memory.recordObservation(state, observation(node("0.0", text = "第二页")), null)
        state = memory.recordObservation(state, observation(node("0.0", text = "第三页")), null)

        assertEquals(2, state.observations.size)
        assertTrue(state.observationSummary.orEmpty().contains("第一页"))
    }

    @Test
    fun `A 结果会清零连续无变化和连续失败`() {
        var state = AgentState(consecutiveNoChange = 2, consecutiveFailure = 2)

        state = memory.recordStep(
            state = state,
            record = record(step = 3, success = true),
            outcome = AgentOutcome.A,
            errorDescription = null,
            summary = "成功",
            notes = emptyList(),
            noChange = false,
        )

        assertEquals(0, state.consecutiveNoChange)
        assertEquals(0, state.consecutiveFailure)
        assertEquals(AgentOutcome.A, state.actionOutcomes.last())
    }

    @Test
    fun `C 且界面无变化时同时累加两个计数`() {
        var state = AgentState()

        state = memory.recordStep(
            state = state,
            record = record(step = 1, success = false),
            outcome = AgentOutcome.C,
            errorDescription = "界面没有变化",
            summary = "失败",
            notes = emptyList(),
            noChange = true,
        )

        assertEquals(1, state.consecutiveNoChange)
        assertEquals(1, state.consecutiveFailure)
        assertEquals(listOf("界面没有变化"), state.errorDescriptions)
    }

    @Test
    fun `B 只累加连续失败并在两次 B 或 C 后要求重新规划`() {
        var state = AgentState()
        state = memory.recordStep(
            state,
            record(step = 1, success = true),
            AgentOutcome.B,
            "错误页面",
            "进入错误页",
            emptyList(),
            noChange = false,
        )
        assertEquals(0, state.consecutiveNoChange)
        assertEquals(1, state.consecutiveFailure)
        assertEquals(false, state.needsReplan)

        state = memory.recordStep(
            state,
            record(step = 2, success = true),
            AgentOutcome.C,
            "无变化",
            "无变化",
            emptyList(),
            noChange = true,
        )

        assertEquals(true, state.needsReplan)
    }

    @Test
    fun `同类失败连续累加`() {
        var state = AgentState()
        repeat(3) { index ->
            state = memory.recordStep(
                state = state,
                record = record(step = index + 1, success = false),
                outcome = AgentOutcome.C,
                errorDescription = "点击失败",
                summary = "失败",
                notes = emptyList(),
                noChange = false,
            )
        }

        assertEquals(3, state.consecutiveFailure)
        assertEquals("tap:点击失败", state.lastFailureSignature)
    }

    @Test
    fun `不同错误或不同工具会重置连续失败计数`() {
        var state = AgentState()
        state = memory.recordStep(
            state = state,
            record = record(step = 1, success = false),
            outcome = AgentOutcome.C,
            errorDescription = "点击失败",
            summary = "失败",
            notes = emptyList(),
            noChange = false,
        )
        state = memory.recordStep(
            state = state,
            record = record(step = 2, success = false),
            outcome = AgentOutcome.C,
            errorDescription = "节点不存在",
            summary = "失败",
            notes = emptyList(),
            noChange = false,
        )
        assertEquals(1, state.consecutiveFailure)

        state = memory.recordStep(
            state = state,
            record = record(step = 3, success = false).copy(toolName = "press_key"),
            outcome = AgentOutcome.C,
            errorDescription = "节点不存在",
            summary = "失败",
            notes = emptyList(),
            noChange = false,
        )
        assertEquals(1, state.consecutiveFailure)
    }

    @Test
    fun `动作历史和笔记按上限裁剪`() {
        var state = AgentState()
        repeat(5) { index ->
            state = memory.recordStep(
                state,
                record(step = index + 1, success = true),
                AgentOutcome.A,
                null,
                "第 $index 步",
                state.importantNotes + "笔记 $index",
                noChange = false,
            )
        }

        assertEquals(3, state.actionHistory.size)
        assertEquals(2, state.importantNotes.size)
        assertEquals("第 4 步", state.summaryHistory.last())
    }

    @Test
    fun `观测摘要包含媒体状态但不包含播放地址`() {
        var state = AgentState()
        val secret = "https://example.test/a.m3u8?fake-token-value"
        state = memory.recordObservation(
            state,
            observation(
                node("0.0", text = "第一页"),
                node("0.1", text = secret, resourceId = "com.huawei.himovceie:id/tvPlayUrl"),
            ),
            MediaState(playbackState = PlaybackState.PLAYING),
        )
        state = memory.recordObservation(state, observation(node("0.0", text = "第二页")), null)
        state = memory.recordObservation(state, observation(node("0.0", text = "第三页")), null)

        val summary = state.observationSummary.orEmpty()
        assertTrue(summary.contains("播放=playing"))
        assertTrue(!summary.contains("example.test"))
        assertTrue(!summary.contains("m3u8"))
    }

    private fun record(step: Int, success: Boolean): AgentActionRecord = AgentActionRecord(
        step = step,
        toolName = "tap",
        argumentsSummary = "{}",
        resultSummary = if (success) "成功" else "失败",
        success = success,
    )
}
