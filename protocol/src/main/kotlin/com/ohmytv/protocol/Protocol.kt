package com.ohmytv.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 手机与 TV 之间 WebSocket 文本消息共用的 JSON 配置。
 * 类型判别字段固定为 `type`，与规格中的协议示例一致。
 */
val ProtocolJson: Json = Json {
    classDiscriminator = "type"
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** 客户端到服务端消息。 */
@Serializable
sealed interface ClientMessage {
    @Serializable
    @SerialName("auth")
    data class Auth(val session: String) : ClientMessage

    @Serializable
    @SerialName("text")
    data class Text(val text: String) : ClientMessage

    @Serializable
    @SerialName("confirm")
    data class Confirm(val id: String, val approved: Boolean) : ClientMessage

    /** 回答 Agent 的提问；[id] 来自 question_request。 */
    @Serializable
    @SerialName("answer")
    data class Answer(val id: String, val answer: String) : ClientMessage

    @Serializable
    @SerialName("cancel")
    data object Cancel : ClientMessage

    /**
     * 连接心跳。浏览器无法发送原生 Ping 帧，只能由网页定期发这条轻量消息；
     * 服务端只回 [ServerMessage.Pong] 并刷新活动时间，不进入业务处理。
     */
    @Serializable
    @SerialName("ping")
    data object Ping : ClientMessage

    /** 搜索影视仓。关键词由服务端再次校验长度和字符。 */
    @Serializable
    @SerialName("search")
    data class Search(val keyword: String) : ClientMessage

    /**
     * 起播请求：按关键词播放第一个结果，或播放已选择的搜索结果卡片。
     * [cardNodeId] 来自上一次搜索结果的 nodeId，服务端会重新观测并拒绝过期节点。
     */
    @Serializable
    @SerialName("play")
    data class Play(
        val keyword: String? = null,
        val cardNodeId: String? = null,
        val cardTitle: String? = null,
        val cardSource: String? = null,
        /** 剧集序号，从 1 开始。 */
        val episode: Int = 1,
        /** 起播后是否尝试进入全屏。 */
        val fullscreen: Boolean = true,
    ) : ClientMessage

    /** 播放控制动作，取值见 [PlaybackActionNames]。 */
    @Serializable
    @SerialName("playback_action")
    data class PlaybackAction(val action: String) : ClientMessage

    /** 打开目标应用的历史记录页；[pluginId] 由服务端按已安装插件解析。 */
    @Serializable
    @SerialName("plugin_history")
    data class PluginHistory(val pluginId: String) : ClientMessage
    /**
     * 直接设备操作。行走骨架阶段只开放固定动作，
     * [action] 取值见 [DeviceActionNames]。
     */
    @Serializable
    @SerialName("device")
    data class Device(
        val action: String,
        val nodeId: String? = null,
        val packageName: String? = null,
        val key: String? = null,
        val text: String? = null,
        val submit: Boolean = false,
        /** 点击前用于确认界面未变化的期望值，来自上一次观测。 */
        val expectedText: String? = null,
        val expectedResourceId: String? = null,
        val expectedBounds: BoundsDto? = null,
        /** 坐标点击。与 nodeId 二选一。 */
        val x: Int? = null,
        val y: Int? = null,
        /** 按键次数，1..10。 */
        val count: Int? = null,
        /** 滑动方向，取值见 SwipeDirection 的枚举名。 */
        val direction: String? = null,
        /** 滑动时长，100..2000 毫秒。 */
        val durationMs: Long? = null,
        /** 截图或 UI dump 的原因，仅用于审计展示。 */
        val reason: String? = null,
    ) : ClientMessage
}

/** 手机端可以发送的设备动作名称。 */
object DeviceActionNames {
    const val STATUS: String = "status"
    const val LAUNCH_APP: String = "launch_app"
    const val OBSERVE: String = "observe"
    const val TAP: String = "tap"
    const val SET_TEXT: String = "set_text"
    const val PRESS_KEY: String = "press_key"
    const val SWIPE: String = "swipe"
    const val SCREENSHOT: String = "screenshot"
    const val MEDIA_STATE: String = "media_state"
    const val DUMP_UI: String = "dump_ui"

    /** 服务端只接受这组固定动作。 */
    val ALL: Set<String> = setOf(
        STATUS,
        LAUNCH_APP,
        OBSERVE,
        TAP,
        SET_TEXT,
        PRESS_KEY,
        SWIPE,
        SCREENSHOT,
        MEDIA_STATE,
        DUMP_UI,
    )
}

/** 网页可以发送的固定播放控制动作。 */
object PlaybackActionNames {
    const val PLAY_PAUSE: String = "play_pause"
    const val VOLUME_UP: String = "volume_up"
    const val VOLUME_DOWN: String = "volume_down"
    const val FAST_FORWARD: String = "fast_forward"
    const val BACK: String = "back"

    /** 服务端只接受这组固定动作。 */
    val ALL: Set<String> = setOf(PLAY_PAUSE, VOLUME_UP, VOLUME_DOWN, FAST_FORWARD, BACK)
}

/** 协议与设备通道共用的限制，避免两端常量漂移。 */
object DeviceLimits {
    const val MAX_NODE_PATH_SEGMENTS: Int = 25
    const val MAX_SET_TEXT_LENGTH: Int = 200
    const val MAX_EXPECTED_FIELD_LENGTH: Int = 300
    const val MAX_OBSERVATION_NODES: Int = 400
    const val MAX_KEY_COUNT: Int = 10
    const val MAX_REASON_LENGTH: Int = 200
    const val MIN_SWIPE_DURATION_MS: Long = 100L
    const val MAX_SWIPE_DURATION_MS: Long = 2_000L
    const val MAX_SCREEN_COORDINATE: Int = 20_000
    // base64 后约 3.9MB，仍在 4MB WebSocket 帧上限内。
    const val MAX_SCREENSHOT_BYTES: Int = 2_900_000
    const val MAX_SEARCH_KEYWORD_LENGTH: Int = 100
    const val MAX_NODE_ID_LENGTH: Int = 200
    const val MAX_CARD_FIELD_LENGTH: Int = 300
    const val MAX_EPISODE_INDEX: Int = 500

    /** 节点路径只允许十进制下标，段数与 UI 树最大深度保持一致。 */
    val NODE_ID_PATTERN: Regex = Regex(
        "^\\d+(\\.\\d+){0,${MAX_NODE_PATH_SEGMENTS - 1}}$",
    )
}

/** 服务端到客户端消息。 */
@Serializable
sealed interface ServerMessage {
    @Serializable
    @SerialName("state")
    data class State(val state: String, val detail: String? = null) : ServerMessage

    @Serializable
    @SerialName("confirm_request")
    data class ConfirmRequest(
        val id: String,
        val action: String,
        val reason: String,
    ) : ServerMessage

    /** Agent 需要用户补充信息；网页展示问题并回传 answer。 */
    @Serializable
    @SerialName("question_request")
    data class QuestionRequest(
        val id: String,
        val question: String,
        val defaultValue: String? = null,
    ) : ServerMessage

    /**
     * 确认结果。`result` 取值为 approved、denied 或 timeout，
     * 网页据此展示“已允许”“已拒绝”或“超时拒绝”。
     */
    @Serializable
    @SerialName("confirm_result")
    data class ConfirmResult(
        val id: String,
        val result: String,
        val approved: Boolean,
        val action: String? = null,
    ) : ServerMessage

    @Serializable
    @SerialName("task_done")
    data class TaskDone(val summary: String) : ServerMessage

    /**
     * 当前任务状态。WebSocket 认证成功后立即推送一次，
     * 手机重连时无需等待新任务即可看到 Agent 或播放的最近状态。
     * [state] 取值包括 idle、running、playback、cancelled、done、error。
     */
    @Serializable
    @SerialName("task_status")
    data class TaskStatus(
        val state: String,
        val detail: String? = null,
        val updatedAtMillis: Long = 0L,
        /**
         * 发起任务的设备名；其他设备据此知道该等谁，与「谁在跑」的忙碌提示一致。
         * 已脱敏，未脱敏的设备名不进入协议。
         */
        val ownerDeviceName: String? = null,
    ) : ServerMessage

    @Serializable
    @SerialName("error")
    data class Error(
        val message: String,
        /** 结构化错误码，例如 LLM_NOT_CONFIGURED、LLM_TIMEOUT。 */
        val code: String? = null,
    ) : ServerMessage

    /** Agent 单步进度。字段已脱敏，不包含播放地址或凭证。 */
    @Serializable
    @SerialName("agent_step")
    data class AgentStep(
        val step: Int,
        val thought: String? = null,
        val tool: String? = null,
        val summary: String? = null,
        /** A 符合预期、B 进入错误页面、C 无变化或失败。 */
        val outcome: String? = null,
        val mediaState: MediaStateDto? = null,
        /** 本次任务执行路径：fast_path_hit、fast_path_fallback、slow_path。 */
        val path: String? = null,
        /** 缓存状态，取值与 [path] 相同，便于网页展示。 */
        val cacheStatus: String? = null,
    ) : ServerMessage

    @Serializable
    @SerialName("device_status")
    data class DeviceStatus(val status: DeviceStatusDto) : ServerMessage

    @Serializable
    @SerialName("observation")
    data class Observation(val observation: ObservationDto) : ServerMessage

    @Serializable
    @SerialName("action_result")
    data class ActionResult(
        val action: String,
        val success: Boolean,
        val error: String? = null,
    ) : ServerMessage

    @Serializable
    @SerialName("screenshot")
    data class Screenshot(val screenshot: ScreenshotDto) : ServerMessage

    @Serializable
    @SerialName("media_state")
    data class MediaState(val mediaState: MediaStateDto) : ServerMessage

    /** 搜索结果。字段已脱敏，不包含播放地址或运行时凭证。 */
    @Serializable
    @SerialName("search_result")
    data class SearchResult(val result: SearchResultDto) : ServerMessage

    /** 播放编排进度、最终结果或播放控制回执。字段已脱敏。 */
    @Serializable
    @SerialName("playback_state")
    data class PlaybackState(val state: PlaybackStateDto) : ServerMessage

    /** 心跳应答。手机端据此判断连接是否仍然活着，见 [ClientMessage.Ping]。 */
    @Serializable
    @SerialName("pong")
    data object Pong : ServerMessage
}

/** 屏幕坐标，单位为像素。 */
@Serializable
data class BoundsDto(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

/**
 * 扁平化的 UI 节点。nodeId 是从根节点出发的子节点下标路径，
 * 客户端点击时服务端会用当前 UI 树重新解析，避免使用过期坐标。
 */
@Serializable
data class UiNodeDto(
    val nodeId: String,
    val depth: Int,
    val text: String? = null,
    val contentDescription: String? = null,
    val resourceId: String? = null,
    val className: String? = null,
    val bounds: BoundsDto,
    val clickable: Boolean = false,
    val focused: Boolean = false,
)

@Serializable
data class ObservationDto(
    val packageName: String? = null,
    val nodes: List<UiNodeDto> = emptyList(),
    val timestampMs: Long = 0L,
    val truncated: Boolean = false,
    val error: String? = null,
)

@Serializable
data class DeviceCapabilitiesDto(
    val observe: Boolean = false,
    val tap: Boolean = false,
    val setText: Boolean = false,
    val pressKey: Boolean = false,
    val launchApp: Boolean = false,
    val screenshot: Boolean = false,
    val mediaState: Boolean = false,
    val dumpUi: Boolean = false,
    val swipe: Boolean = false,
)

@Serializable
data class DeviceStatusDto(
    val channel: String,
    val available: Boolean,
    val capabilities: DeviceCapabilitiesDto = DeviceCapabilitiesDto(),
    val message: String? = null,
    val activationHint: String? = null,
    /** 网页“启动影视仓”按钮使用的包名，由服务端配置决定。 */
    val targetPackageName: String? = null,
    /** Shizuku 状态：ready、unauthorized、not_running 等。 */
    val shizukuState: String? = null,
    val screenWidth: Int? = null,
    val screenHeight: Int? = null,
)

/** 截图结果；数据只发送给已配对的手机，不写入日志。 */
@Serializable
data class ScreenshotDto(
    val mimeType: String = "image/png",
    val dataBase64: String? = null,
    val isBlack: Boolean = false,
    val reason: String? = null,
    val error: String? = null,
)

@Serializable
data class MediaStateDto(
    val playbackState: String,
    val positionMs: Long? = null,
    val durationMs: Long? = null,
    val volume: Int? = null,
)

@Serializable
data class SearchCardDto(
    val title: String,
    val source: String? = null,
    val note: String? = null,
    val nodeId: String? = null,
)

/**
 * 播放状态。只包含展示字段，不包含播放地址、m3u8 或 token。
 * [step] 取值包括 searching、selecting_card、opening_detail、selecting_episode、
 * starting、verifying、playing、fullscreen、switching_source、control、done。
 */
@Serializable
data class PlaybackStateDto(
    val step: String,
    val success: Boolean = true,
    val message: String? = null,
    val title: String? = null,
    val source: String? = null,
    val episode: Int? = null,
    val fullscreen: Boolean = false,
    val mediaState: MediaStateDto? = null,
    val errorCode: String? = null,
    val error: String? = null,
    val suggestion: String? = null,
    /** 快进能力是否已通过真机验证；null 表示尚未确认。 */
    val fastForwardSupported: Boolean? = null,
    /** 换源过程中已尝试的来源和跳过原因；字段已脱敏。 */
    val attemptedSources: List<SourceAttemptDto> = emptyList(),
    /** 最终成功播放的来源；失败时为空。 */
    val finalSource: String? = null,
)

/** 一次来源尝试的展示字段，不包含播放地址或运行时凭证。 */
@Serializable
data class SourceAttemptDto(
    val source: String,
    val success: Boolean = false,
    val skipped: Boolean = false,
    /** 跳过原因，例如 BLACK_SCREEN、VIP_REQUIRED、TIMEOUT。 */
    val reason: String? = null,
    val message: String? = null,
)

@Serializable
data class SearchResultDto(
    val success: Boolean,
    val keyword: String,
    val resultCount: Int? = null,
    val totalSources: Int? = null,
    val cards: List<SearchCardDto> = emptyList(),
    val fallbackUsed: Boolean = false,
    val source: String? = null,
    val errorCode: String? = null,
    val error: String? = null,
    val suggestion: String? = null,
)
