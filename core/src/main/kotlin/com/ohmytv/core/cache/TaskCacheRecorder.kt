package com.ohmytv.core.cache

import com.ohmytv.core.agent.AgentToolCall
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.ScreenSize
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 把慢路径的成功动作序列转换成可持久化的缓存条目。
 *
 * 只接受不含凭证、不含危险动作、步数不超过 [MAX_STEPS] 的轨迹；
 * 片名、剧集、来源等变量会替换成 `{{变量}}` 占位符，回放时再填充。
 */
object TaskCacheRecorder {
    const val MAX_STEPS: Int = 20
    private const val MAX_ANCHOR_TEXT_LENGTH: Int = 40

    private val IGNORED_TOOLS = setOf("observe", "screenshot", "media_state")
    private val TERMINAL_TOOLS = setOf("finish", "fail", "ask_user")
    private val NODE_TOOLS = setOf("tap", "set_text")
    private val CHINESE_CREDENTIAL_LABELS = listOf("密码", "令牌", "密钥", "口令")
    /** 至少 32 位且同时包含字母和数字的高熵字符串，例如 JWT 或裸 token。 */
    private val HIGH_ENTROPY_TOKEN = Regex(
        "(?=[A-Za-z0-9_-]*[A-Za-z])(?=[A-Za-z0-9_-]*\\d)[A-Za-z0-9_-]{32,}",
    )

    fun isIgnored(toolName: String): Boolean = toolName in IGNORED_TOOLS

    fun isTerminal(toolName: String): Boolean = toolName in TERMINAL_TOOLS

    /**
     * 生成单个缓存步骤；返回 null 表示该步骤含敏感内容或无法安全定位，
     * 调用方应放弃缓存整条轨迹。
     */
    fun buildStep(
        call: AgentToolCall,
        observation: Observation,
        mediaState: MediaState?,
        screenSize: ScreenSize?,
        variables: Map<String, String>,
        /** 具备起播/换源能力的工具名，由调用方从工具目录按能力标签计算。 */
        playbackTools: Set<String> = emptySet(),
    ): CachedStep? {
        val selector = if (call.name in NODE_TOOLS) {
            resolveNode(call, observation)?.let { node ->
                CachedSelector.fromNode(node, screenSize, variables).takeIf { it.hasLocator() }
            } ?: return null
        } else {
            null
        }
        val arguments = buildArguments(call, variables, playbackTools) ?: return null
        return CachedStep(
            toolName = call.name,
            arguments = arguments,
            selector = selector,
            anchor = buildAnchor(observation, mediaState, variables),
        )
    }

    fun buildEntry(
        taskIntent: TaskIntent,
        environment: TaskCacheEnvironment,
        steps: List<CachedStep>,
        finalAnchor: ExpectedAnchor?,
        result: TaskCacheResult,
        now: Long,
    ): TaskCacheEntry? {
        if (steps.isEmpty() || steps.size > MAX_STEPS) {
            return null
        }
        // 原始指令和变量同样会落盘；含凭证时直接放弃缓存。
        if (containsSensitive(taskIntent.raw) ||
            taskIntent.variables.values.any(::containsSensitive)
        ) {
            return null
        }
        val packageName = environment.targetPackageName ?: return null
        return TaskCacheEntry(
            intent = taskIntent.raw,
            normalizedIntent = taskIntent.skeleton,
            keywords = taskIntent.commandKeywords.toList(),
            variables = taskIntent.variables,
            pluginId = environment.pluginId,
            targetPackageName = packageName,
            targetAppVersion = environment.targetAppVersion,
            uiFingerprint = environment.uiFingerprint,
            screenWidth = environment.screenWidth,
            screenHeight = environment.screenHeight,
            steps = steps,
            finalAnchor = finalAnchor,
            result = result,
            successCount = 1,
            failureCount = 0,
            createdAt = now,
            updatedAt = now,
        )
    }

    fun buildResult(
        summary: String?,
        title: String?,
        source: String?,
        episode: Int?,
        playbackState: String?,
        variables: Map<String, String>,
    ): TaskCacheResult = TaskCacheResult(
        summary = templateText(summary, variables)
            ?: SensitiveTextRedactor.redact(summary)
            ?: "任务完成",
        title = templateVariable(title, "title", variables),
        source = templateVariable(source, "source", variables),
        episode = episode,
        playbackState = playbackState,
    )

    fun buildAnchor(
        observation: Observation,
        mediaState: MediaState?,
        variables: Map<String, String> = emptyMap(),
    ): ExpectedAnchor? {
        val nodes = observation.flattenNodes()
        val focused = nodes.firstOrNull { it.focused }
        val keyNode = focused
            ?: nodes.firstOrNull { it.resourceId != null }
            ?: nodes.firstOrNull { !it.displayText().isNullOrBlank() }
        val resourceId = SensitiveTextRedactor
            .redactNodeText(keyNode?.resourceId, keyNode?.resourceId)
            ?.takeIf { it != SensitiveTextRedactor.MASK }
        val focusedText = focused?.displayText()
        // 片名等变量会随意图变化；包含变量的文本不能作为锚点，否则换片名必然回退。
        val text = if (containsVariable(focusedText, variables)) {
            null
        } else {
            focusedText
                ?.let { SensitiveTextRedactor.redact(it) }
                ?.takeIf { it != SensitiveTextRedactor.MASK }
                ?.take(MAX_ANCHOR_TEXT_LENGTH)
        }
        val playbackState = mediaState?.playbackState?.name
            ?.lowercase()
            ?.takeIf { it != "unknown" }
        return ExpectedAnchor(
            resourceId = resourceId,
            text = text,
            focused = focused?.let { true },
            mediaState = playbackState,
        ).takeIf { !it.isEmpty() }
    }

    private fun CachedSelector.hasLocator(): Boolean =
        resourceId != null || contentDescription != null || text != null || relativeBounds != null

    private fun resolveNode(call: AgentToolCall, observation: Observation): UiNode? {
        val nodes = observation.flattenNodes()
        val nodeId = call.arguments.stringOrNull("nodeId")
        if (nodeId != null) {
            return nodes.firstOrNull { it.nodeId == nodeId }
        }
        val x = call.arguments.intOrNull("x")
        val y = call.arguments.intOrNull("y")
        if (x == null || y == null) {
            return null
        }
        return nodes
            .filter { it.bounds.contains(x, y) }
            .minByOrNull { it.area() }
    }

    private fun buildArguments(
        call: AgentToolCall,
        variables: Map<String, String>,
        playbackTools: Set<String> = emptySet(),
    ): JsonObject? {
        val result = linkedMapOf<String, JsonElement>()
        call.arguments.forEach { (key, value) ->
            if (key == "nodeId" && call.name in NODE_TOOLS) {
                return@forEach
            }
            // cardNodeId 是旧观测中的树位置路径，回放时可能指向另一张卡片。
            // 只保留 keyword，让起播编排重新搜索并解析结果。
            if (key == "cardNodeId" && call.name in playbackTools) {
                return@forEach
            }
            when (value) {
                is JsonPrimitive -> {
                    val raw = value.content
                    val templated = templateArgument(key, raw, variables)
                    val redacted = if (templated.isEmpty()) {
                        templated
                    } else {
                        SensitiveTextRedactor.redact(templated)
                    }
                    if (redacted != templated) {
                        return null
                    }
                    result[key] = if (value.isString || templated != raw) {
                        JsonPrimitive(templated)
                    } else {
                        value
                    }
                }

                else -> {
                    val serialized = value.toString()
                    val redacted = SensitiveTextRedactor.redact(serialized)
                    if (redacted != serialized) {
                        return null
                    }
                    result[key] = value
                }
            }
        }
        if (call.name in playbackTools) {
            // 起播步骤始终保留剧集占位符，便于后续“播放第三集”复用同一脚本。
            if (result["episode"] == null) {
                result["episode"] = JsonPrimitive("{{episode}}")
            }
            // 原步骤只按 cardNodeId 选卡片时，改用片名关键词重新搜索。
            if (result["keyword"] == null && call.arguments["cardNodeId"] != null) {
                if (variables["title"] == null) {
                    return null
                }
                result["keyword"] = JsonPrimitive("{{title}}")
            }
        }
        return JsonObject(result)
    }

    private fun templateArgument(
        key: String,
        raw: String,
        variables: Map<String, String>,
    ): String {
        if (key == "episode") {
            return "{{episode}}"
        }
        var result = raw
        variables["title"]?.takeIf { it.isNotBlank() }?.let { title ->
            result = result.replace(title, "{{title}}")
        }
        variables["source"]?.takeIf { it.isNotBlank() }?.let { source ->
            result = result.replace(source, "{{source}}")
        }
        return result
    }

    private fun templateText(text: String?, variables: Map<String, String>): String? {
        var result = text ?: return null
        variables["title"]?.takeIf { it.isNotBlank() }?.let { title ->
            result = result.replace(title, "{{title}}")
        }
        variables["source"]?.takeIf { it.isNotBlank() }?.let { source ->
            result = result.replace(source, "{{source}}")
        }
        variables["episode"]?.takeIf { it.isNotBlank() }?.let { episode ->
            result = result.replace(Regex("第\\s*${Regex.escape(episode)}\\s*集"), "第 {{episode}} 集")
        }
        return SensitiveTextRedactor.redact(result)
    }

    private fun templateVariable(
        value: String?,
        key: String,
        variables: Map<String, String>,
    ): String? {
        val safe = SensitiveTextRedactor.redact(value) ?: return null
        val variable = variables[key]
        return when {
            variable == null -> safe
            safe == variable -> "{{$key}}"
            safe.contains(variable) -> safe.replace(variable, "{{$key}}")
            else -> safe
        }
    }

    private fun containsVariable(text: String?, variables: Map<String, String>): Boolean =
        text != null && variables.values.any { value ->
            value.isNotBlank() && text.contains(value)
        }

    /**
     * 缓存落盘前的额外敏感检查。
     *
     * SensitiveTextRedactor 负责 URL、m3u8 和 key=value 凭证；这里再拒绝
     * Bearer 令牌、中文凭证标签和长高熵字符串，避免裸 token 写入缓存文件。
     */
    private fun containsSensitive(value: String): Boolean {
        if (value.isBlank()) {
            return false
        }
        val redacted = SensitiveTextRedactor.redact(value) ?: return true
        if (redacted != value.trim()) {
            return true
        }
        val lower = value.lowercase()
        if (CHINESE_CREDENTIAL_LABELS.any { it in lower }) {
            return true
        }
        if (lower.contains("bearer ")) {
            return true
        }
        return HIGH_ENTROPY_TOKEN.containsMatchIn(value)
    }

    private fun UiNode.area(): Long =
        (bounds.right - bounds.left).toLong() * (bounds.bottom - bounds.top).toLong()

    private fun Bounds.contains(x: Int, y: Int): Boolean =
        x in left..right && y in top..bottom

    private fun JsonObject.stringOrNull(name: String): String? =
        (this[name] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.intOrNull(name: String): Int? =
        (this[name] as? JsonPrimitive)?.content?.toIntOrNull()
}
