package com.ohmytv.core.playback

import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes
import com.ohmytv.core.device.resourceName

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

/** 快速搜索页中的一个来源入口。 */
data class SourceEntry(
    /** 已脱敏的来源展示名。 */
    val name: String,
    /** 来源卡片的节点路径；点击前必须重新观测。 */
    val nodeId: String,
    val title: String? = null,
    val note: String? = null,
)

/** 快速搜索页的结构化解析结果。 */
data class SourceListSnapshot(
    /** 是否识别为快速搜索/来源选择页。 */
    val found: Boolean = false,
    /** 页面显示“没有找到其他数据源”的空状态。 */
    val emptyHint: Boolean = false,
    val sources: List<SourceEntry> = emptyList(),
)

/** 一次来源尝试的记录，供网页和最终结果展示。 */
data class SourceAttempt(
    /** 已脱敏的来源展示名。 */
    val source: String,
    val success: Boolean = false,
    val skipped: Boolean = false,
    val reason: SourceSkipReason? = null,
    val message: String? = null,
)

/** 界面上命中的阻断关键词。 */
data class SourceBlock(
    val reason: SourceSkipReason,
    val keyword: String,
    val evidence: String? = null,
)

/** 参与阻断判定的单段文本；[clickable] 表示它来自可点击按钮。 */
data class SourceTextSignal(
    val text: String,
    val clickable: Boolean = false,
)

/** 黑屏判定的单个证据信号。 */
enum class PlaybackHealthSignal {
    /** 截图被判定为全黑。 */
    BLACK_SCREENSHOT,

    /** UI 树既没有播放器节点，也没有有效文本。 */
    NO_UI_CONTENT,

    /** 媒体状态明确不是播放中/已暂停。 */
    NO_PLAYBACK,
}

/** 黑屏/无播放的多信号判定结果。 */
data class PlaybackHealthAssessment(
    val failed: Boolean,
    val signals: Set<PlaybackHealthSignal> = emptySet(),
    val reason: SourceSkipReason? = null,
)

/** 判定来源是否被 VIP、登录或购买提示阻断。 */
object SourceBlockClassifier {

    /**
     * 保守关键词：只有出现在动作短语、短按钮文本或来源名称中才判定为阻断，
     * 避免把“会员可享受高清画质”这类介绍文本误判为付费墙。
     */
    fun classify(
        observation: Observation,
        sourceName: String? = null,
    ): SourceBlock? {
        val signals = mutableListOf<SourceTextSignal>()
        collect(observation.nodes, signals)
        val block = classifyTexts(signals)
        return block ?: classifySourceName(sourceName)
    }

    /** 仅根据来源名称判定；用于在点击来源前预过滤。 */
    fun classifySourceName(sourceName: String?): SourceBlock? {
        val text = sourceName?.trim().orEmpty()
        if (text.isEmpty()) {
            return null
        }
        val reason = classifyReason(text, clickable = false, isSourceName = true)
            ?: return null
        return SourceBlock(
            reason = reason.first,
            keyword = reason.second,
            evidence = SensitiveTextRedactor.redact(text),
        )
    }

    /**
     * 起播后的播放页只按强动作短语判定阻断。
     *
     * 播放器控制栏常驻可点击的“会员/VIP”入口，弱关键词在此场景下会把
     * 正在播放的来源误判为付费墙。
     */
    fun classifyPlaybackPage(observation: Observation): SourceBlock? {
        val signals = mutableListOf<SourceTextSignal>()
        collect(observation.nodes, signals)
        return classifyStrongTexts(signals)
    }

    /** 直接对一组文本信号分类，便于单元测试。 */
    fun classifyTexts(signals: List<SourceTextSignal>): SourceBlock? {
        signals.forEach { signal ->
            val text = signal.text.trim()
            if (text.isEmpty()) {
                return@forEach
            }
            val reason = classifyReason(
                text = text,
                clickable = signal.clickable,
                isSourceName = false,
            ) ?: return@forEach
            return SourceBlock(
                reason = reason.first,
                keyword = reason.second,
                evidence = SensitiveTextRedactor.redact(text),
            )
        }
        return null
    }

    private fun classifyStrongTexts(signals: List<SourceTextSignal>): SourceBlock? {
        signals.forEach { signal ->
            val text = signal.text.trim()
            if (text.isEmpty()) {
                return@forEach
            }
            val reason = classifyStrongReason(text) ?: return@forEach
            return SourceBlock(
                reason = reason.first,
                keyword = reason.second,
                evidence = SensitiveTextRedactor.redact(text),
            )
        }
        return null
    }

    private fun classifyReason(
        text: String,
        clickable: Boolean,
        isSourceName: Boolean,
    ): Pair<SourceSkipReason, String>? {
        val lower = text.lowercase()
        // 强动作短语可以在任意文本中出现；单个“购买/付费/充值”只在来源名或按钮中判定。
        classifyStrongReason(lower)?.let { return it }
        if (isSourceName) {
            PURCHASE_SHORT_KEYWORDS.firstOrNull { it in lower }?.let {
                return SourceSkipReason.PURCHASE_REQUIRED to it
            }
            VIP_NAME_KEYWORDS.firstOrNull { it in lower }?.let {
                return SourceSkipReason.VIP_REQUIRED to it
            }
            LOGIN_NAME_KEYWORDS.firstOrNull { it in lower }?.let {
                return SourceSkipReason.LOGIN_REQUIRED to it
            }
        }
        // 只有可点击按钮或完整标签才按短关键词判定，避免“会员介绍”这类普通文本误判。
        val exactLabel = lower in EXACT_LABELS
        if (clickable || exactLabel) {
            PURCHASE_SHORT_KEYWORDS.firstOrNull { it in lower }?.let {
                return SourceSkipReason.PURCHASE_REQUIRED to it
            }
            VIP_SHORT_KEYWORDS.firstOrNull { it in lower }?.let {
                return SourceSkipReason.VIP_REQUIRED to it
            }
            LOGIN_SHORT_KEYWORDS.firstOrNull { it in lower }?.let {
                return SourceSkipReason.LOGIN_REQUIRED to it
            }
        }
        return null
    }

    /** 只匹配动作短语，不匹配“会员/VIP”等弱关键词。 */
    private fun classifyStrongReason(text: String): Pair<SourceSkipReason, String>? {
        val lower = text.lowercase()
        PURCHASE_STRONG_PHRASES.firstOrNull { it in lower }?.let {
            return SourceSkipReason.PURCHASE_REQUIRED to it
        }
        LOGIN_PHRASES.firstOrNull { it in lower }?.let {
            return SourceSkipReason.LOGIN_REQUIRED to it
        }
        VIP_PHRASES.firstOrNull { it in lower }?.let {
            return SourceSkipReason.VIP_REQUIRED to it
        }
        return null
    }

    private fun collect(nodes: List<com.ohmytv.core.device.UiNode>, result: MutableList<SourceTextSignal>) {
        nodes.forEach { node ->
            val text = node.text?.trim()?.takeIf { it.isNotEmpty() }
                ?: node.contentDescription?.trim()?.takeIf { it.isNotEmpty() }
            if (text != null) {
                result += SourceTextSignal(text = text, clickable = node.clickable)
            }
            if (node.children.isNotEmpty()) {
                collect(node.children, result)
            }
        }
    }

    private val PURCHASE_STRONG_PHRASES = listOf(
        "试看结束", "立即购买", "付费观看", "开通付费", "购买后观看", "付费后观看",
        "立即开通", "确认支付", "微信支付", "支付宝支付",
    )
    private val LOGIN_PHRASES = listOf(
        "请登录", "请先登录", "立即登录", "去登录", "登录观看",
    )
    private val VIP_PHRASES = listOf(
        "vip专享", "vip会员", "会员专享", "仅限会员", "开通会员", "开通vip",
    )
    private val VIP_NAME_KEYWORDS = listOf("vip", "会员")
    private val LOGIN_NAME_KEYWORDS = listOf("登录")
    private val PURCHASE_SHORT_KEYWORDS = listOf(
        "购买", "付费", "充值", "开通", "续费", "支付", "解锁", "升级会员",
    )
    private val VIP_SHORT_KEYWORDS = listOf("vip", "会员")
    private val LOGIN_SHORT_KEYWORDS = listOf("登录")
    private val EXACT_LABELS = setOf(
        "vip", "会员", "登录", "购买", "付费", "充值", "开通", "支付",
    )
}

/** 结合截图、UI 树和媒体状态判断黑屏/无播放。 */
object PlaybackHealthJudge {

    /** 至少两个信号同时成立才判定失败，单一信号不足以跳过来源。 */
    fun assess(
        screenshotBlack: Boolean?,
        uiHasContent: Boolean,
        mediaState: PlaybackState?,
    ): PlaybackHealthAssessment {
        val signals = buildSet {
            if (screenshotBlack == true) {
                add(PlaybackHealthSignal.BLACK_SCREENSHOT)
            }
            if (!uiHasContent) {
                add(PlaybackHealthSignal.NO_UI_CONTENT)
            }
            if (mediaState == PlaybackState.IDLE) {
                // UNKNOWN 表示读取失败或无法判断，不能当作“没有播放”的证据。
                add(PlaybackHealthSignal.NO_PLAYBACK)
            }
        }
        if (signals.size < MIN_SIGNALS_FOR_FAILURE) {
            return PlaybackHealthAssessment(failed = false, signals = signals)
        }
        val reason = if (PlaybackHealthSignal.BLACK_SCREENSHOT in signals) {
            SourceSkipReason.BLACK_SCREEN
        } else {
            SourceSkipReason.NO_PLAYBACK
        }
        return PlaybackHealthAssessment(failed = true, signals = signals, reason = reason)
    }

    /** UI 树是否有播放器节点或有效文本；播放地址字段不算有效内容。 */
    fun hasMeaningfulUi(observation: Observation, playerVisible: Boolean): Boolean {
        if (playerVisible) {
            return true
        }
        return observation.flattenNodes().any { node ->
            val text = node.displayText()
            !text.isNullOrBlank() && node.resourceName() != "tvPlayUrl"
        }
    }

    private const val MIN_SIGNALS_FOR_FAILURE = 2
}
