package com.onmytv.protocol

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
}
