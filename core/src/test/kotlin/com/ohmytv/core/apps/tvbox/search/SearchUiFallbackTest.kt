package com.ohmytv.core.apps.tvbox.search

import com.ohmytv.core.search.SearchErrorCode

import com.ohmytv.core.device.Key
import com.ohmytv.core.device.Observation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SearchUiFallbackTest {
    private val config = SearchPollConfig(
        uiTimeoutMs = 2_000L,
        pollIntervalMs = 100L,
        emptyStableMs = 300L,
    )

    @Test
    fun `假影视仓按输入框搜索按钮顺序完成界面搜索`() = runTest {
        val device = FallbackDeviceGateway(
            initialObservation = mockHomeObservation(),
            resultsObservation = mockObservation(),
            submitNodeId = "0.1",
        )
        val fallback = SearchUiFallback(
            device = device,
            targetPackageName = MOCK_PACKAGE,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val result = fallback.search("庆余年")

        val completed = assertIs<UiSearchAttempt.Completed>(result)
        assertEquals(4, completed.state.resultCount)
        assertEquals(4, completed.state.cards.size)
        assertEquals(
            listOf(
                RecordedAction.Observe,
                RecordedAction.Tap("0.0"),
                RecordedAction.SetText("0.0", "庆余年", submit = false),
                RecordedAction.Observe,
                RecordedAction.Tap("0.1"),
            ),
            device.actions.take(5),
        )
    }

    @Test
    fun `真实影视仓按 etSearch 和 tvSearch 完成界面搜索`() = runTest {
        val device = FallbackDeviceGateway(
            initialObservation = realSearchObservation(),
            resultsObservation = realTvboxObservation(),
            submitNodeId = "0.2",
        )
        val fallback = SearchUiFallback(
            device = device,
            targetPackageName = REAL_PACKAGE,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val result = fallback.search("庆余年")

        val completed = assertIs<UiSearchAttempt.Completed>(result)
        assertEquals(12, completed.state.resultCount)
        assertTrue(device.actions.contains(RecordedAction.SetText("0.1", "庆余年", submit = false)))
        assertTrue(device.actions.contains(RecordedAction.Tap("0.2")))
    }

    @Test
    fun `没有搜索按钮时使用确认键提交`() = runTest {
        val inputOnly = Observation(
            packageName = REAL_PACKAGE,
            nodes = listOf(uiNode("0.1", resourceId = REAL_PREFIX + "etSearch")),
        )
        val device = FallbackDeviceGateway(
            initialObservation = inputOnly,
            resultsObservation = realTvboxObservation(),
        )
        val fallback = SearchUiFallback(
            device = device,
            targetPackageName = REAL_PACKAGE,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val result = fallback.search("庆余年")

        assertIs<UiSearchAttempt.Completed>(result)
        assertTrue(device.actions.contains(RecordedAction.PressKey(Key.DPAD_CENTER)))
    }

    @Test
    fun `当前页面没有输入框时先启动目标应用`() = runTest {
        val device = FallbackDeviceGateway(
            initialObservation = emptyObservation(),
            resultsObservation = mockObservation(),
            submitNodeId = "0.1",
            observationAfterLaunch = mockHomeObservation(),
        )
        val fallback = SearchUiFallback(
            device = device,
            targetPackageName = MOCK_PACKAGE,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val result = fallback.search("庆余年")

        assertIs<UiSearchAttempt.Completed>(result)
        assertTrue(device.actions.contains(RecordedAction.LaunchApp(MOCK_PACKAGE)))
    }

    @Test
    fun `首页有搜索入口时点击入口而不是启动应用`() = runTest {
        val entry = Observation(
            packageName = REAL_PACKAGE,
            nodes = listOf(uiNode("0.5", text = "搜索", clickable = true)),
        )
        val device = FallbackDeviceGateway(
            initialObservation = entry,
            resultsObservation = mockObservation(),
            submitNodeId = "0.1",
            tapDestinations = mapOf("0.5" to mockHomeObservation()),
        )
        val fallback = SearchUiFallback(
            device = device,
            targetPackageName = REAL_PACKAGE,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val result = fallback.search("庆余年")

        assertIs<UiSearchAttempt.Completed>(result)
        assertTrue(device.actions.contains(RecordedAction.Tap("0.5")))
        assertFalse(device.actions.any { it is RecordedAction.LaunchApp })
    }

    @Test
    fun `无障碍不可用时返回结构化错误且不执行动作`() = runTest {
        val device = FallbackDeviceGateway(
            initialObservation = mockHomeObservation(),
            status = unavailableStatus(),
        )
        val fallback = SearchUiFallback(
            device = device,
            targetPackageName = MOCK_PACKAGE,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val result = fallback.search("庆余年")

        val failed = assertIs<UiSearchAttempt.Failed>(result)
        assertEquals(SearchErrorCode.DEVICE_UNAVAILABLE, failed.errorCode)
        assertTrue(failed.suggestion.orEmpty().isNotEmpty())
        assertTrue(device.actions.isEmpty())
    }

    @Test
    fun `输入文本失败时返回界面回退失败`() = runTest {
        val device = FallbackDeviceGateway(
            initialObservation = mockHomeObservation(),
            status = availableStatus(),
            failSetText = true,
        )
        val fallback = SearchUiFallback(
            device = device,
            targetPackageName = MOCK_PACKAGE,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val result = fallback.search("庆余年")

        val failed = assertIs<UiSearchAttempt.Failed>(result)
        assertEquals(SearchErrorCode.UI_FALLBACK_FAILED, failed.errorCode)
    }

    @Test
    fun `始终找不到输入框时有界失败`() = runTest {
        val device = FallbackDeviceGateway(
            initialObservation = emptyObservation(),
            status = availableStatus(),
        )
        val fallback = SearchUiFallback(
            device = device,
            targetPackageName = MOCK_PACKAGE,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val result = fallback.search("庆余年")

        val failed = assertIs<UiSearchAttempt.Failed>(result)
        assertEquals(SearchErrorCode.UI_FALLBACK_FAILED, failed.errorCode)
        assertTrue(device.actions.contains(RecordedAction.LaunchApp(MOCK_PACKAGE)))
        assertTrue(device.actions.size <= 20)
    }

    @Test
    fun `界面搜索稳定空结果时返回空`() = runTest {
        val emptyResults = mockObservation(cards = emptyList(), totalSources = 0)
        val device = FallbackDeviceGateway(
            initialObservation = mockHomeObservation(),
            resultsObservation = emptyResults,
            submitNodeId = "0.1",
        )
        val fallback = SearchUiFallback(
            device = device,
            targetPackageName = MOCK_PACKAGE,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val result = fallback.search("不存在的片名")

        assertIs<UiSearchAttempt.Empty>(result)
    }

    @Test
    fun `控制通道缺少文本输入能力时返回不可用`() = runTest {
        val device = FallbackDeviceGateway(
            initialObservation = mockHomeObservation(),
            status = availableStatus().copy(
                capabilities = availableStatus().capabilities.copy(setText = false),
            ),
        )
        val fallback = SearchUiFallback(
            device = device,
            targetPackageName = MOCK_PACKAGE,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val result = fallback.search("庆余年")

        val failed = assertIs<UiSearchAttempt.Failed>(result)
        assertEquals(SearchErrorCode.DEVICE_UNAVAILABLE, failed.errorCode)
    }

    @Test
    fun `点击搜索入口失败时返回结构化失败`() = runTest {
        val entry = Observation(
            packageName = REAL_PACKAGE,
            nodes = listOf(uiNode("0.5", text = "搜索", clickable = true)),
        )
        val device = FallbackDeviceGateway(
            initialObservation = entry,
            status = availableStatus(),
            failTapNodeIds = setOf("0.5"),
        )
        val fallback = SearchUiFallback(
            device = device,
            targetPackageName = REAL_PACKAGE,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val result = fallback.search("庆余年")

        val failed = assertIs<UiSearchAttempt.Failed>(result)
        assertEquals(SearchErrorCode.UI_FALLBACK_FAILED, failed.errorCode)
    }

    @Test
    fun `启动应用失败时返回结构化失败`() = runTest {
        val device = FallbackDeviceGateway(
            initialObservation = emptyObservation(),
            status = availableStatus(),
            failLaunch = true,
        )
        val fallback = SearchUiFallback(
            device = device,
            targetPackageName = MOCK_PACKAGE,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val result = fallback.search("庆余年")

        val failed = assertIs<UiSearchAttempt.Failed>(result)
        assertEquals(SearchErrorCode.UI_FALLBACK_FAILED, failed.errorCode)
    }

    @Test
    fun `点击输入框失败时返回结构化失败`() = runTest {
        val device = FallbackDeviceGateway(
            initialObservation = mockHomeObservation(),
            status = availableStatus(),
            failTapNodeIds = setOf("0.0"),
        )
        val fallback = SearchUiFallback(
            device = device,
            targetPackageName = MOCK_PACKAGE,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val result = fallback.search("庆余年")

        val failed = assertIs<UiSearchAttempt.Failed>(result)
        assertEquals(SearchErrorCode.UI_FALLBACK_FAILED, failed.errorCode)
    }

    @Test
    fun `无法提交搜索时返回结构化失败`() = runTest {
        val inputOnly = Observation(
            packageName = REAL_PACKAGE,
            nodes = listOf(uiNode("0.1", resourceId = REAL_PREFIX + "etSearch")),
        )
        val device = FallbackDeviceGateway(
            initialObservation = inputOnly,
            status = availableStatus(),
            failPressKey = true,
        )
        val fallback = SearchUiFallback(
            device = device,
            targetPackageName = REAL_PACKAGE,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val result = fallback.search("庆余年")

        val failed = assertIs<UiSearchAttempt.Failed>(result)
        assertEquals(SearchErrorCode.UI_FALLBACK_FAILED, failed.errorCode)
    }

    @Test
    fun `按钮点击失败后改用确认键提交`() = runTest {
        val device = FallbackDeviceGateway(
            initialObservation = mockHomeObservation(),
            resultsObservation = mockObservation(),
            submitNodeId = "0.1",
            failTapNodeIds = setOf("0.1"),
        )
        val fallback = SearchUiFallback(
            device = device,
            targetPackageName = MOCK_PACKAGE,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val result = fallback.search("庆余年")

        assertIs<UiSearchAttempt.Completed>(result)
        assertTrue(device.actions.contains(RecordedAction.PressKey(Key.DPAD_CENTER)))
    }

    @Test
    fun `嵌套节点中的输入框也能识别`() = runTest {
        val nestedHome = Observation(
            packageName = MOCK_PACKAGE,
            nodes = listOf(
                uiNode("0", contentDescription = "根节点").copy(
                    children = listOf(
                        uiNode("0.0", resourceId = MOCK_PREFIX + "mock_search_input"),
                        uiNode(
                            "0.1",
                            text = "搜索",
                            resourceId = MOCK_PREFIX + "mock_search_button",
                            clickable = true,
                        ),
                    ),
                ),
            ),
        )
        val device = FallbackDeviceGateway(
            initialObservation = nestedHome,
            resultsObservation = mockObservation(),
            submitNodeId = "0.1",
        )
        val fallback = SearchUiFallback(
            device = device,
            targetPackageName = MOCK_PACKAGE,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val result = fallback.search("庆余年")

        assertIs<UiSearchAttempt.Completed>(result)
        assertTrue(device.actions.contains(RecordedAction.SetText("0.0", "庆余年", submit = false)))
    }

    @Test
    fun `启动应用后仍可点击首页搜索入口`() = runTest {
        val homeWithEntry = Observation(
            packageName = MOCK_PACKAGE,
            nodes = listOf(uiNode("0.5", text = "搜索", clickable = true)),
        )
        val device = FallbackDeviceGateway(
            initialObservation = emptyObservation(),
            resultsObservation = mockObservation(),
            submitNodeId = "0.1",
            observationAfterLaunch = homeWithEntry,
            tapDestinations = mapOf("0.5" to mockHomeObservation()),
        )
        val fallback = SearchUiFallback(
            device = device,
            targetPackageName = MOCK_PACKAGE,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val result = fallback.search("庆余年")

        assertIs<UiSearchAttempt.Completed>(result)
        assertTrue(device.actions.contains(RecordedAction.LaunchApp(MOCK_PACKAGE)))
        assertTrue(device.actions.contains(RecordedAction.Tap("0.5")))
    }
}
