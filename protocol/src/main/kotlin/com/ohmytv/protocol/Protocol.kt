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

    @Serializable
    @SerialName("cancel")
    data object Cancel : ClientMessage

    /** 搜索影视仓。关键词由服务端再次校验长度和字符。 */
    @Serializable
    @SerialName("search")
    data class Search(val keyword: String) : ClientMessage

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
}

/** 协议与设备通道共用的限制，避免两端常量漂移。 */
object DeviceLimits {
    const val MAX_NODE_PATH_SEGMENTS: Int = 25
    const val MAX_SET_TEXT_LENGTH: Int = 200
    const val MAX_EXPECTED_FIELD_LENGTH: Int = 300
    const val MAX_OBSERVATION_NODES: Int = 400
    const val MAX_SEARCH_KEYWORD_LENGTH: Int = 100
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

    @Serializable
    @SerialName("task_done")
    data class TaskDone(val summary: String) : ServerMessage

    @Serializable
    @SerialName("error")
    data class Error(val message: String) : ServerMessage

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

    /** 搜索结果。字段已脱敏，不包含播放地址或运行时凭证。 */
    @Serializable
    @SerialName("search_result")
    data class SearchResult(val result: SearchResultDto) : ServerMessage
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
)

@Serializable
data class SearchCardDto(
    val title: String,
    val source: String? = null,
    val note: String? = null,
    val nodeId: String? = null,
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
