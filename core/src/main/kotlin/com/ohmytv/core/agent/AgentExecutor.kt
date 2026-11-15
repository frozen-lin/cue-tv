package com.ohmytv.core.agent

import com.ohmytv.core.apps.TvAppPlugin
import com.ohmytv.core.device.EmptyInstalledAppsProvider
import com.ohmytv.core.device.InstalledAppsProvider
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.LlmErrorCode
import com.ohmytv.core.llm.LlmException
import com.ohmytv.core.llm.LlmMessage
import com.ohmytv.core.llm.LlmRequest
import com.ohmytv.core.llm.LlmResponse
import com.ohmytv.core.llm.LlmTool
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Executor 的决策结果。 */
sealed interface AgentDecision {
    data class ToolCall(val call: AgentToolCall) : AgentDecision

    data class Invalid(val reason: String, val thought: String? = null) : AgentDecision
}

/**
 * Executor：每一步选择一个工具。
 *
 * 优先使用 native tool calling；模型明确不支持工具调用时，回退到
 * `{"tool": "...", "arguments": {...}}` JSON 输出。两种方式都失败时返回 invalid action。
 */
class AgentExecutor(
    private val llm: LlmClient,
    private val config: AgentConfig = AgentConfig(),
    /** 目标应用包名；写入提示词，避免模型猜测 launch_app 的参数。 */
    private val targetPackageName: String? = null,
    /** 目标应用显示名；来自激活插件，写入目标应用信息。 */
    private val targetAppName: String? = null,
    /** 已安装可启动应用清单；写入提示词，避免模型猜其他应用的包名。 */
    private val installedApps: InstalledAppsProvider = EmptyInstalledAppsProvider,
    /** 已激活的插件；用于按前台应用注入导航要点。 */
    private val activePlugins: List<TvAppPlugin> = emptyList(),
) {

    /** 模型已经明确返回“不支持工具调用”后，后续步骤直接走 JSON 模式。 */
    private var nativeToolCallingUnsupported: Boolean = false

    suspend fun decide(
        task: AgentTask,
        state: AgentState,
        observation: Observation?,
        mediaState: MediaState?,
        /** 本次任务实际可用的工具规格；由调用方从 AgentToolCatalog 注入。 */
        tools: List<LlmTool>,
    ): AgentDecision {
        val baseMessages = listOf(
            LlmMessage(role = "system", content = AgentPrompts.systemPrompt()),
            LlmMessage(
                role = "user",
                content = AgentPrompts.executorPrompt(
                    task,
                    state,
                    observation,
                    mediaState,
                    tools,
                    targetPackageName,
                    targetAppName,
                    installedApps.apps(),
                    activePlugins,
                ),
            ),
        )
        if (!nativeToolCallingUnsupported) {
            try {
                val response = complete(LlmRequest(messages = baseMessages, tools = tools))
                return parseResponse(response)
            } catch (error: LlmException) {
                if (error.errorCode != LlmErrorCode.TOOL_CALL_UNSUPPORTED) {
                    throw error
                }
                nativeToolCallingUnsupported = true
            }
        }
        val jsonMessages = baseMessages + LlmMessage(
            role = "user",
            content = "当前模型不支持工具调用。请只输出 JSON：{\"tool\":\"工具名\",\"arguments\":{...}}",
        )
        val response = complete(LlmRequest(messages = jsonMessages))
        return parseJsonResponse(response)
    }

    private suspend fun complete(request: LlmRequest): LlmResponse {
        return try {
            withTimeout(config.llmTimeoutMs) { llm.complete(request) }
        } catch (error: TimeoutCancellationException) {
            throw LlmException(LlmErrorCode.TIMEOUT, "LLM 调用超时", error)
        }
    }

    private fun parseResponse(response: LlmResponse): AgentDecision {
        val message = response.message
        val thought = message.content?.takeIf { it.isNotBlank() }
            ?: response.reasoning?.takeIf { it.isNotBlank() }
        val toolCall = message.toolCalls.firstOrNull()
        if (toolCall != null) {
            if (toolCall.name.isBlank()) {
                return AgentDecision.Invalid("工具调用缺少名称", thought)
            }
            return AgentDecision.ToolCall(
                AgentToolCall(
                    name = toolCall.name,
                    arguments = parseArguments(toolCall.argumentsJson),
                    thought = thought,
                ),
            )
        }
        val content = message.content
            ?: return AgentDecision.Invalid("LLM 没有返回工具调用或内容", null)
        return parseJsonToolCall(content, thought)
            ?: AgentDecision.Invalid("LLM 返回的内容不是可解析的工具调用", thought)
    }

    private fun parseJsonResponse(response: LlmResponse): AgentDecision {
        val content = response.message.content
            ?: return AgentDecision.Invalid("LLM 没有返回 JSON 内容", null)
        return parseJsonToolCall(content, null)
            ?: AgentDecision.Invalid("LLM 返回的 JSON 无法解析为工具调用", content.take(200))
    }

    private fun parseJsonToolCall(content: String, thought: String?): AgentDecision? {
        val candidate = actionSection(content) ?: content
        val json = extractJsonObject(candidate) ?: return null
        val toolName = json.stringOrNull("tool")
            ?: json.stringOrNull("name")
            ?: json.stringOrNull("action")
            ?: return null
        if (toolName.isBlank()) {
            return null
        }
        val arguments = when (val raw = json["arguments"] ?: json["args"]) {
            is JsonObject -> raw
            is JsonPrimitive -> parseArguments(raw.content)
            else -> JsonObject(emptyMap())
        }
        val jsonThought = json.stringOrNull("thought") ?: thought
        return AgentDecision.ToolCall(
            AgentToolCall(
                name = toolName,
                arguments = arguments,
                thought = jsonThought,
                description = json.stringOrNull("description"),
            ),
        )
    }

    private fun parseArguments(raw: String?): JsonObject {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text == "null") {
            return JsonObject(emptyMap())
        }
        return runCatching { Json.parseToJsonElement(text).jsonObject }.getOrElse {
            JsonObject(emptyMap())
        }
    }

    /** 支持 MobileAgent 的 `### Action ###` 分节。 */
    private fun actionSection(content: String): String? =
        ACTION_SECTION.find(content)?.groupValues?.getOrNull(1)?.trim()

    /**
     * 从任意文本中提取第一个完整 JSON 对象，跳过字符串中的大括号。
     * 只做宽松解析，不执行任何脚本。
     */
    private fun extractJsonObject(text: String): JsonObject? {
        val start = text.indexOf('{')
        if (start < 0) {
            return null
        }
        var depth = 0
        var inString = false
        var escaped = false
        for (index in start until text.length) {
            val char = text[index]
            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
            } else {
                when (char) {
                    '"' -> inString = true
                    '{' -> depth += 1
                    '}' -> {
                        depth -= 1
                        if (depth == 0) {
                            val candidate = text.substring(start, index + 1)
                            return runCatching {
                                Json.parseToJsonElement(candidate).jsonObject
                            }.getOrNull()
                        }
                    }
                }
            }
        }
        return null
    }

    private fun JsonObject.stringOrNull(name: String): String? =
        (this[name] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }

    private companion object {
        val ACTION_SECTION = Regex(
            "###\\s*Action\\s*###\\s*(.*)",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    }
}
