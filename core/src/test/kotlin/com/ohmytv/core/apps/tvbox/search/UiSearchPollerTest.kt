package com.ohmytv.core.apps.tvbox.search

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class UiSearchPollerTest {
    private val config = SearchPollConfig(
        uiTimeoutMs = 8_000L,
        pollIntervalMs = 300L,
        emptyStableMs = 1_500L,
    )

    @Test
    fun `首次零结果不会立即判定为空`() = runTest {
        val observations = listOf(
            realTvboxObservation(summary = "搜索(0/32)", cards = emptyList()),
            realTvboxObservation(summary = "搜索(0/32)", cards = emptyList()),
            realTvboxObservation(summary = "搜索(12/32)"),
        )
        var index = 0
        val poller = UiSearchPoller(config) { testScheduler.currentTime }

        val result = poller.poll {
            observations[minOf(index, observations.lastIndex)].also { index += 1 }
        }

        assertEquals(UiPollStatus.RESULTS, result.status)
        assertEquals(12, result.state.resultCount)
        assertEquals(2, result.state.cards.size)
        assertTrue(testScheduler.currentTime < config.emptyStableMs)
    }

    @Test
    fun `零结果持续到稳定窗口才判定为空`() = runTest {
        val zero = realTvboxObservation(summary = "搜索(0/32)", cards = emptyList())
        val poller = UiSearchPoller(config) { testScheduler.currentTime }

        val result = poller.poll { zero }

        assertEquals(UiPollStatus.EMPTY, result.status)
        assertTrue(testScheduler.currentTime >= config.emptyStableMs)
    }

    @Test
    fun `有数量但卡片为空时继续轮询直到超时`() = runTest {
        val countOnly = realTvboxObservation(summary = "搜索(1/32)", cards = emptyList())
        var calls = 0
        val poller = UiSearchPoller(config) { testScheduler.currentTime }

        val result = poller.poll { calls += 1; countOnly }

        assertEquals(UiPollStatus.COUNT_ONLY, result.status)
        assertEquals(1, result.state.resultCount)
        assertTrue(result.state.cards.isEmpty())
        assertTrue(calls > 1)
        assertTrue(testScheduler.currentTime >= config.uiTimeoutMs)
    }

    @Test
    fun `没有搜索结果页时到超时返回未找到`() = runTest {
        val poller = UiSearchPoller(config) { testScheduler.currentTime }

        val result = poller.poll { mockHomeObservation() }

        assertEquals(UiPollStatus.NOT_FOUND, result.status)
        assertTrue(testScheduler.currentTime >= config.uiTimeoutMs)
    }

    @Test
    fun `连续观测错误时提前结束轮询`() = runTest {
        val errorObservation = com.ohmytv.core.device.Observation(error = "读取当前界面失败")
        var calls = 0
        val poller = UiSearchPoller(config) { testScheduler.currentTime }

        val result = poller.poll { calls += 1; errorObservation }

        assertEquals(UiPollStatus.NOT_FOUND, result.status)
        assertEquals(config.maxConsecutiveObservationErrors, calls)
    }

    @Test
    fun `非法轮询配置被拒绝`() {
        kotlin.test.assertFailsWith<IllegalArgumentException> {
            SearchPollConfig(uiTimeoutMs = 0)
        }
        kotlin.test.assertFailsWith<IllegalArgumentException> {
            SearchPollConfig(pollIntervalMs = 0)
        }
        kotlin.test.assertFailsWith<IllegalArgumentException> {
            SearchPollConfig(emptyStableMs = -1)
        }
        kotlin.test.assertFailsWith<IllegalArgumentException> {
            SearchPollConfig(maxConsecutiveObservationErrors = 0)
        }
    }

    @Test
    fun `只有空结果提示时稳定窗口后返回空`() = runTest {
        val emptyHint = com.ohmytv.core.device.Observation(
            packageName = MOCK_PACKAGE,
            nodes = listOf(
                uiNode(
                    "0.0",
                    text = "没有找到相关结果",
                    resourceId = MOCK_PREFIX + "mock_empty_result",
                ),
            ),
        )
        val poller = UiSearchPoller(config) { testScheduler.currentTime }

        val result = poller.poll { emptyHint }

        assertEquals(UiPollStatus.EMPTY, result.status)
        assertTrue(testScheduler.currentTime >= config.emptyStableMs)
    }

    @Test
    fun `观测错误后恢复仍可返回结果`() = runTest {
        val errorObservation = com.ohmytv.core.device.Observation(error = "读取当前界面失败")
        val observations = listOf(errorObservation, realTvboxObservation())
        var index = 0
        val poller = UiSearchPoller(config) { testScheduler.currentTime }

        val result = poller.poll {
            observations[minOf(index, observations.lastIndex)].also { index += 1 }
        }

        assertEquals(UiPollStatus.RESULTS, result.status)
        assertEquals(12, result.state.resultCount)
    }

    @Test
    fun `观测错误会重置空结果稳定窗口`() = runTest {
        val zero = realTvboxObservation(summary = "搜索(0/32)", cards = emptyList())
        val errorObservation = com.ohmytv.core.device.Observation(error = "读取当前界面失败")
        // 先累计一段 0 结果，再连续观测失败，之后重新累计稳定窗口。
        val observations = listOf(
            zero,
            zero,
            zero,
            errorObservation,
            zero,
            zero,
            zero,
            zero,
            zero,
            zero,
            zero,
        )
        var index = 0
        val poller = UiSearchPoller(config) { testScheduler.currentTime }

        val result = poller.poll {
            observations[minOf(index, observations.lastIndex)].also { index += 1 }
        }

        assertEquals(UiPollStatus.EMPTY, result.status)
        // 0 结果从第二次连续零结果重新计时，总耗时应晚于单个稳定窗口。
        assertTrue(testScheduler.currentTime > config.emptyStableMs)
    }

    @Test
    fun `空结果提示未到稳定窗口时超时返回空`() = runTest {
        val emptyHint = com.ohmytv.core.device.Observation(
            packageName = MOCK_PACKAGE,
            nodes = listOf(
                uiNode(
                    "0.0",
                    text = "没有找到相关结果",
                    resourceId = MOCK_PREFIX + "mock_empty_result",
                ),
            ),
        )
        val poller = UiSearchPoller(
            config.copy(uiTimeoutMs = 1_000L, emptyStableMs = 100_000L),
        ) { testScheduler.currentTime }

        val result = poller.poll { emptyHint }

        assertEquals(UiPollStatus.EMPTY, result.status)
        assertTrue(testScheduler.currentTime >= 1_000L)
    }
}
