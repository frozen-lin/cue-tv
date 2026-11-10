package com.ohmytv.core.apps.tvbox.search

import com.ohmytv.core.device.Observation
import kotlinx.coroutines.delay

/** 搜索结果轮询参数。结果页会先渲染 0，再异步填充，因此需要稳定窗口。 */
data class SearchPollConfig(
    val uiTimeoutMs: Long = 8_000L,
    val pollIntervalMs: Long = 300L,
    val emptyStableMs: Long = 1_500L,
    val maxConsecutiveObservationErrors: Int = 3,
) {
    init {
        require(uiTimeoutMs > 0) { "搜索结果超时必须大于 0" }
        require(pollIntervalMs > 0) { "轮询间隔必须大于 0" }
        require(emptyStableMs >= 0) { "空结果稳定窗口不能为负数" }
        require(maxConsecutiveObservationErrors > 0) { "观测错误上限必须大于 0" }
    }
}

/** 轮询结束时的状态。 */
enum class UiPollStatus {
    /** 有结果数量且至少一张卡片。 */
    RESULTS,

    /** 有结果数量但卡片为空，常见于虚拟化列表。 */
    COUNT_ONLY,

    /** 结果数量稳定为 0 或页面显示空结果提示。 */
    EMPTY,

    /** 到时限仍未出现搜索结果页。 */
    NOT_FOUND,
}

data class UiPollResult(
    val status: UiPollStatus,
    val state: SearchUiSnapshot,
)

/** 按稳定窗口轮询搜索结果页。 */
class UiSearchPoller(
    private val config: SearchPollConfig = SearchPollConfig(),
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    suspend fun poll(observe: suspend () -> Observation): UiPollResult {
        val startedAt = nowMillis()
        var zeroSinceMillis: Long? = null
        var lastState = SearchUiSnapshot()
        var consecutiveErrors = 0

        while (true) {
            val observation = observe()
            if (observation.error != null) {
                consecutiveErrors += 1
                // 观测失败打断连续性，空结果必须重新累计稳定窗口。
                zeroSinceMillis = null
                if (consecutiveErrors >= config.maxConsecutiveObservationErrors) {
                    return UiPollResult(UiPollStatus.NOT_FOUND, lastState)
                }
            } else {
                consecutiveErrors = 0
                val state = SearchResultParser.parse(observation)
                lastState = state
                when {
                    state.found && (state.resultCount ?: 0) > 0 -> {
                        zeroSinceMillis = null
                        if (state.cards.isNotEmpty()) {
                            return UiPollResult(UiPollStatus.RESULTS, state)
                        }
                        // 有数量但卡片为空：继续轮询，超时后返回数量。
                    }

                    state.found && state.resultCount == 0 -> {
                        val now = nowMillis()
                        val since = zeroSinceMillis ?: now.also { zeroSinceMillis = it }
                        if (now - since >= config.emptyStableMs) {
                            return UiPollResult(UiPollStatus.EMPTY, state)
                        }
                    }

                    state.found && state.emptyHint -> {
                        val now = nowMillis()
                        val since = zeroSinceMillis ?: now.also { zeroSinceMillis = it }
                        if (now - since >= config.emptyStableMs) {
                            return UiPollResult(UiPollStatus.EMPTY, state)
                        }
                    }

                    else -> zeroSinceMillis = null
                }
            }

            if (nowMillis() - startedAt >= config.uiTimeoutMs) {
                return UiPollResult(timeoutStatus(lastState), lastState)
            }
            delay(config.pollIntervalMs)
        }
    }

    private fun timeoutStatus(state: SearchUiSnapshot): UiPollStatus = when {
        state.found && (state.resultCount ?: 0) > 0 -> UiPollStatus.COUNT_ONLY
        state.found && state.resultCount == 0 -> UiPollStatus.EMPTY
        state.found && state.emptyHint -> UiPollStatus.EMPTY
        else -> UiPollStatus.NOT_FOUND
    }
}
