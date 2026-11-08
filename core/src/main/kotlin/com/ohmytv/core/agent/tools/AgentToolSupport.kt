package com.ohmytv.core.agent.tools

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.protocol.DeviceLimits
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val CONTROL_CHARACTER_PATTERN = Regex("[\\u0000-\\u001F\\u007F]")

/** 统一的失败结果，摘要始终脱敏。 */
internal fun failure(toolName: String, message: String): AgentToolResult =
    AgentToolResult(toolName = toolName, success = false, summary = redact(message))

internal fun actionResult(toolName: String, success: Boolean, message: String?): AgentToolResult =
    AgentToolResult(
        toolName = toolName,
        success = success,
        summary = redact(message ?: if (success) "操作成功" else "操作失败"),
    )

internal fun redact(text: String?): String = SensitiveTextRedactor.redact(text).orEmpty()

internal fun redactNullable(text: String?): String? = SensitiveTextRedactor.redact(text)

internal fun validateKeyword(keyword: String): String? {
    val trimmed = keyword.trim()
    if (trimmed.isEmpty()) {
        return "关键词不能为空"
    }
    if (trimmed.length > DeviceLimits.MAX_SEARCH_KEYWORD_LENGTH) {
        return "关键词不能超过 ${DeviceLimits.MAX_SEARCH_KEYWORD_LENGTH} 个字符"
    }
    if (CONTROL_CHARACTER_PATTERN.containsMatchIn(trimmed)) {
        return "关键词包含非法字符"
    }
    return null
}

internal fun validateNodeId(nodeId: String): String? {
    if (nodeId.length > DeviceLimits.MAX_NODE_ID_LENGTH ||
        !DeviceLimits.NODE_ID_PATTERN.matches(nodeId)
    ) {
        return "节点 ID 格式不正确"
    }
    return null
}

internal fun playbackSummary(result: PlaybackResult, title: String?, episode: Int?): String {
    val safeTitle = SensitiveTextRedactor.redact(title) ?: "节目"
    val episodeText = episode?.let { " 第 $it 集" } ?: ""
    val source = SensitiveTextRedactor.redact(result.source)
    return buildString {
        append("已开始播放《$safeTitle》$episodeText")
        if (!source.isNullOrBlank()) {
            append("，来源：$source")
        }
    }
}

internal fun JsonObject.stringOrNull(name: String): String? =
    (this[name] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }

internal fun JsonObject.intOrNull(name: String): Int? =
    (this[name] as? JsonPrimitive)?.content?.toIntOrNull()

internal fun JsonObject.longOrNull(name: String): Long? =
    (this[name] as? JsonPrimitive)?.content?.toLongOrNull()

internal fun JsonObject.booleanOrDefault(name: String, default: Boolean): Boolean =
    (this[name] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: default

internal fun Bounds.containsPoint(x: Int, y: Int): Boolean =
    x in left..right && y in top..bottom
