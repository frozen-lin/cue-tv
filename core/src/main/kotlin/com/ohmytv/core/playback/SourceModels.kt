package com.ohmytv.core.playback

/** 换源时跳过某个来源的结构化原因。 */
enum class SourceSkipReason {
    /** 截图、UI 树和媒体状态至少两个信号显示黑屏或没有画面。 */
    BLACK_SCREEN,

    /** 媒体状态明确不是播放中/已暂停，且没有其他可用信号证明已起播。 */
    NO_PLAYBACK,

    /** 来源要求 VIP 会员。 */
    VIP_REQUIRED,

    /** 来源要求登录。 */
    LOGIN_REQUIRED,

    /** 来源要求购买、付费、充值或试看已结束。 */
    PURCHASE_REQUIRED,

    /** 点击来源入口失败。 */
    TAP_FAILED,

    /** 选择来源后详情页的来源文本没有变化。 */
    SOURCE_UNCHANGED,

    /** 单个来源的处理超时。 */
    TIMEOUT,

    /** 未能回到或进入详情页。 */
    DETAIL_NOT_REACHED,

    /** 其他原因。 */
    OTHER,
}

/** 一次来源尝试的记录，供网页和最终结果展示。 */
data class SourceAttempt(
    /** 已脱敏的来源展示名。 */
    val source: String,
    val success: Boolean = false,
    val skipped: Boolean = false,
    val reason: SourceSkipReason? = null,
    val message: String? = null,
)
