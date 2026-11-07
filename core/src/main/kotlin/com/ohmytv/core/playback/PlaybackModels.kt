package com.ohmytv.core.playback

import com.ohmytv.core.device.MediaState

/** 播放编排当前所处的步骤，供网页展示。 */
enum class PlaybackStep {
    SEARCHING,
    SELECTING_CARD,
    OPENING_DETAIL,
    SELECTING_EPISODE,
    STARTING,
    VERIFYING,
    PLAYING,
    FULLSCREEN,
    DONE,
}

/** 播放编排的结构化错误码。 */
enum class PlaybackErrorCode {
    INVALID_REQUEST,
    DEVICE_UNAVAILABLE,
    SEARCH_FAILED,
    EMPTY_RESULT,
    CARD_NOT_FOUND,
    CARD_STALE,
    DETAIL_NOT_REACHED,
    EPISODE_NOT_FOUND,
    PLAYBACK_NOT_STARTED,
    TIMEOUT,
    INTERNAL_ERROR,
}

/**
 * 一次起播请求。
 *
 * [keyword] 与 [cardNodeId] 至少提供一个：
 * - 只给关键词时，搜索后播放第一个结果；
 * - 给 cardNodeId 时播放网页上已选择的卡片。
 */
data class PlaybackRequest(
    val keyword: String? = null,
    val cardNodeId: String? = null,
    val cardTitle: String? = null,
    val cardSource: String? = null,
    val episode: Int = 1,
    val fullscreen: Boolean = true,
)

/** 编排过程中的进度事件，不包含播放地址或运行时凭证。 */
data class PlaybackProgress(
    val step: PlaybackStep,
    val message: String? = null,
    val title: String? = null,
    val source: String? = null,
    val episode: Int? = null,
    val mediaState: MediaState? = null,
    val fullscreen: Boolean = false,
)

/** 编排最终结果。 */
data class PlaybackResult(
    val success: Boolean,
    val step: PlaybackStep,
    val title: String? = null,
    val source: String? = null,
    val episode: Int? = null,
    val mediaState: MediaState = MediaState(),
    val fullscreen: Boolean = false,
    val cardNodeId: String? = null,
    val errorCode: PlaybackErrorCode? = null,
    val error: String? = null,
    val suggestion: String? = null,
    val warnings: List<String> = emptyList(),
)

/** 播放编排的超时和轮询参数；所有步骤都必须有界。 */
data class PlaybackConfig(
    val detailTimeoutMs: Long = 8_000L,
    val verifyTimeoutMs: Long = 12_000L,
    val pollIntervalMs: Long = 500L,
    val fullscreenTimeoutMs: Long = 4_000L,
    val overallTimeoutMs: Long = 45_000L,
    val maxConsecutiveObservationErrors: Int = 3,
) {
    init {
        require(detailTimeoutMs > 0) { "详情页超时必须大于 0" }
        require(verifyTimeoutMs > 0) { "起播确认超时必须大于 0" }
        require(pollIntervalMs > 0) { "轮询间隔必须大于 0" }
        require(fullscreenTimeoutMs > 0) { "全屏确认超时必须大于 0" }
        require(overallTimeoutMs > 0) { "总超时必须大于 0" }
        require(maxConsecutiveObservationErrors > 0) { "观测错误上限必须大于 0" }
    }
}
