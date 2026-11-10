package com.ohmytv.core.apps.tvbox.search

import com.ohmytv.core.device.ActionResult
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.search.SearchErrorCode

/** 界面搜索的执行结果。 */
sealed interface UiSearchAttempt {
    data class Completed(val state: SearchUiSnapshot) : UiSearchAttempt

    data class Empty(val state: SearchUiSnapshot? = null) : UiSearchAttempt

    data class Failed(
        val errorCode: SearchErrorCode,
        val message: String,
        val suggestion: String? = null,
    ) : UiSearchAttempt
}

/** 界面搜索执行器，抽成接口以便编排器单测断言回退次数。 */
interface UiSearchExecutor {
    suspend fun search(keyword: String): UiSearchAttempt
}

/**
 * 通过无障碍节点完成 UI 搜索回退。
 *
 * 中文输入使用 ACTION_SET_TEXT，不使用 adb shell input text；
 * ADBKeyboard 仅作为后续版本的兜底方案，本工单不执行。
 */
class SearchUiFallback(
    private val device: DeviceGateway,
    private val targetPackageName: String,
    private val poller: UiSearchPoller = UiSearchPoller(),
) : UiSearchExecutor {
    override suspend fun search(keyword: String): UiSearchAttempt {
        val status = device.status()
        if (!status.available) {
            return failed(
                SearchErrorCode.DEVICE_UNAVAILABLE,
                "没有可用的电视控制通道",
                ENABLE_CHANNEL_SUGGESTION,
            )
        }
        if (!status.capabilities.observe || !status.capabilities.tap || !status.capabilities.setText) {
            return failed(
                SearchErrorCode.DEVICE_UNAVAILABLE,
                "当前控制通道不支持界面搜索",
                ENABLE_CHANNEL_SUGGESTION,
            )
        }

        var observation = device.observe()
        var input = findInput(observation)
        if (input == null) {
            val entry = findSearchEntry(observation)
            if (entry != null) {
                val tap = tapEntry(entry)
                if (!tap.success) {
                    return failed(
                        SearchErrorCode.UI_FALLBACK_FAILED,
                        tap.error ?: "点击搜索入口失败",
                        SEARCH_PAGE_SUGGESTION,
                    )
                }
                observation = awaitInput()
            } else {
                val launch = device.launchApp(targetPackageName)
                if (!launch.success) {
                    return failed(
                        SearchErrorCode.UI_FALLBACK_FAILED,
                        launch.error ?: "启动影视仓失败",
                        SEARCH_PAGE_SUGGESTION,
                    )
                }
                observation = awaitInput()
                if (findInput(observation) == null) {
                    // 首页可能只有“搜索”入口而没有输入框，启动后需要再点一次入口。
                    val postLaunchEntry = findSearchEntry(observation)
                    if (postLaunchEntry != null) {
                        val tap = tapEntry(postLaunchEntry)
                        if (!tap.success) {
                            return failed(
                                SearchErrorCode.UI_FALLBACK_FAILED,
                                tap.error ?: "点击搜索入口失败",
                                SEARCH_PAGE_SUGGESTION,
                            )
                        }
                        observation = awaitInput()
                    }
                }
            }
            input = findInput(observation) ?: return failed(
                SearchErrorCode.UI_FALLBACK_FAILED,
                "没有找到搜索输入框",
                SEARCH_PAGE_SUGGESTION,
            )
        }

        val focus = device.tap(
            nodeId = input.nodeId,
            expectedText = input.displayText(),
            expectedResourceId = input.resourceId,
            expectedBounds = input.bounds,
        )
        if (!focus.success) {
            return failed(
                SearchErrorCode.UI_FALLBACK_FAILED,
                focus.error ?: "点击搜索输入框失败",
                SEARCH_PAGE_SUGGESTION,
            )
        }

        val typed = device.setText(
            nodeId = input.nodeId,
            text = keyword,
            submit = false,
            expectedText = input.displayText(),
            expectedResourceId = input.resourceId,
            expectedBounds = input.bounds,
        )
        if (!typed.success) {
            return failed(
                SearchErrorCode.UI_FALLBACK_FAILED,
                typed.error ?: "输入搜索词失败",
                SEARCH_PAGE_SUGGESTION,
            )
        }

        observation = device.observe()
        val button = findButton(observation)
        var submitted = false
        if (button != null) {
            submitted = device.tap(
                nodeId = button.nodeId,
                expectedText = button.displayText(),
                expectedResourceId = button.resourceId,
                expectedBounds = button.bounds,
            ).success
        }
        if (!submitted) {
            submitted = device.pressKey(Key.DPAD_CENTER).success
        }
        if (!submitted) {
            return failed(
                SearchErrorCode.UI_FALLBACK_FAILED,
                "无法提交搜索",
                "请确认影视仓停在搜索页，或启用 Shizuku 通道后重试。",
            )
        }

        val result = poller.poll { device.observe() }
        return when (result.status) {
            UiPollStatus.RESULTS, UiPollStatus.COUNT_ONLY -> UiSearchAttempt.Completed(result.state)
            UiPollStatus.EMPTY, UiPollStatus.NOT_FOUND -> UiSearchAttempt.Empty(result.state)
        }
    }

    private suspend fun awaitInput(): Observation {
        var observation = device.observe()
        repeat(MAX_INPUT_OBSERVE_ATTEMPTS - 1) {
            if (findInput(observation) != null) {
                return observation
            }
            device.waitFor(INPUT_WAIT_MS)
            observation = device.observe()
        }
        return observation
    }

    private suspend fun tapEntry(entry: UiNode): ActionResult =
        device.tap(
            nodeId = entry.nodeId,
            expectedText = entry.displayText(),
            expectedResourceId = entry.resourceId,
            expectedBounds = entry.bounds,
        )

    private fun findInput(observation: Observation): UiNode? =
        flatten(observation).firstOrNull { it.resourceName() in INPUT_IDS }

    private fun findButton(observation: Observation): UiNode? =
        flatten(observation).firstOrNull { it.resourceName() in BUTTON_IDS }

    private fun findSearchEntry(observation: Observation): UiNode? =
        flatten(observation).firstOrNull { node ->
            node.clickable && node.displayText() == SEARCH_ENTRY_TEXT
        }

    private fun flatten(observation: Observation): Sequence<UiNode> =
        observation.nodes.asSequence().flatMap { it.flattenNode() }

    private fun UiNode.flattenNode(): Sequence<UiNode> = sequence {
        yield(this@flattenNode)
        children.forEach { yieldAll(it.flattenNode()) }
    }

    private fun UiNode.resourceName(): String? =
        resourceId?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }

    private fun UiNode.displayText(): String? =
        text?.trim()?.takeIf { it.isNotEmpty() } ?: contentDescription?.trim()?.takeIf { it.isNotEmpty() }

    private fun failed(
        errorCode: SearchErrorCode,
        message: String,
        suggestion: String?,
    ): UiSearchAttempt.Failed = UiSearchAttempt.Failed(
        errorCode = errorCode,
        message = message,
        suggestion = suggestion,
    )

    private companion object {
        const val MAX_INPUT_OBSERVE_ATTEMPTS: Int = 6
        const val INPUT_WAIT_MS: Long = 500L
        const val SEARCH_ENTRY_TEXT: String = "搜索"
        const val ENABLE_CHANNEL_SUGGESTION: String =
            "请在电视上启用无障碍服务，或安装并授权 Shizuku 后重试。"
        const val SEARCH_PAGE_SUGGESTION: String =
            "请确认影视仓停在首页或搜索页后重试。"
        val INPUT_IDS = setOf("etSearch", "mock_search_input")
        val BUTTON_IDS = setOf("tvSearch", "mock_search_button")
    }
}
