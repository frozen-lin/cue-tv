package com.ohmytv.core.playback

import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.search.SearchOutcome
import com.ohmytv.core.time.Clock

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
    /** 正在打开快速搜索并切换到其他来源。 */
    SWITCHING_SOURCE,
    DONE,
}

/**
 * 播放编排的宽接口。
 *
 * server 命令层与 Agent 循环都依赖该接口而不是具体的 [PlaybackOrchestrator]，
 * 使新增应用插件可以替换播放编排实现而不改动通用层，与 [SearchGateway] 对称。
 */
interface PlaybackOrchestratorPort {
    suspend fun play(
        request: PlaybackRequest,
        cachedSearch: SearchOutcome? = null,
        /** 每次操作设备前调用；控制权被接管时返回 false，编排立即取消。 */
        isActive: () -> Boolean = { true },
        onProgress: suspend (PlaybackProgress) -> Unit = {},
    ): PlaybackResult
}

/**
 * 构造播放编排所需的共享依赖。
 *
 * 插件工厂（`TvAppPlugin.playbackOrchestratorPort`）用该 context 构造自己的
 * 播放编排实现；宿主不再为每个应用写死装配代码。
 */
data class PlaybackDependencies(
    val device: DeviceGateway,
    val searchGateway: SearchGateway?,
    val clock: Clock,
    val targetPackageName: String? = null,
)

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
    /** 当前来源被 VIP、登录或购买提示阻断。 */
    SOURCE_BLOCKED,
    /** 快速搜索页没有其他可用来源。 */
    NO_USABLE_SOURCE,
    /** 已尝试所有来源，均无法播放。 */
    ALL_SOURCES_FAILED,
    TIMEOUT,
    INTERNAL_ERROR,
}

/**
 * 一次起播请求。
 *
 * [keyword] 与 [cardNodeId] 至少提供一个：
 * - 只给关键词时，优先播放标题完全匹配的结果，否则播放第一个结果；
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
    /** 已尝试的来源及跳过原因，供网页展示。 */
    val attemptedSources: List<SourceAttempt> = emptyList(),
    /** 最终成功播放的来源。 */
    val finalSource: String? = null,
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
    /** 已尝试的来源及跳过原因。 */
    val attemptedSources: List<SourceAttempt> = emptyList(),
    /** 最终成功播放的来源。 */
    val finalSource: String? = null,
)

/** 播放编排的超时和轮询参数；所有步骤都必须有界。 */
data class PlaybackConfig(
    val detailTimeoutMs: Long = 8_000L,
    val verifyTimeoutMs: Long = 12_000L,
    val pollIntervalMs: Long = 500L,
    /** 起播确认期间两次截图的最小间隔，避免观测变快后每轮都截图。 */
    val screenshotIntervalMs: Long = 2_500L,
    val fullscreenTimeoutMs: Long = 4_000L,
    val overallTimeoutMs: Long = 45_000L,
    val maxConsecutiveObservationErrors: Int = 3,
    /** 换源时最多尝试的来源数量（含首个来源）。 */
    val maxSources: Int = 6,
    /** 单个来源的等待和起播确认超时。 */
    val sourceAttemptTimeoutMs: Long = 20_000L,
    /** 换源阶段的总超时，避免来源多时无限延长。 */
    val fallbackOverallTimeoutMs: Long = 120_000L,
    /** 暂时停用自动换源（黑屏判定真机可靠性不足），可恢复；关闭后只保留单源行为。 */
    val sourceFallbackEnabled: Boolean = false,
) {
    init {
        require(detailTimeoutMs > 0) { "详情页超时必须大于 0" }
        require(verifyTimeoutMs > 0) { "起播确认超时必须大于 0" }
        require(pollIntervalMs > 0) { "轮询间隔必须大于 0" }
        require(screenshotIntervalMs > 0) { "截图间隔必须大于 0" }
        require(fullscreenTimeoutMs > 0) { "全屏确认超时必须大于 0" }
        require(overallTimeoutMs > 0) { "总超时必须大于 0" }
        require(maxConsecutiveObservationErrors > 0) { "观测错误上限必须大于 0" }
        require(maxSources > 0) { "最大来源数必须大于 0" }
        require(sourceAttemptTimeoutMs > 0) { "单源超时必须大于 0" }
        require(fallbackOverallTimeoutMs > 0) { "换源总超时必须大于 0" }
    }
}
