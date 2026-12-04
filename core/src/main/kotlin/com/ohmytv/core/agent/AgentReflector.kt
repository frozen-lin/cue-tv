package com.ohmytv.core.agent

import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.device.UiObservationErrors
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes
import com.ohmytv.core.device.resourceName
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.LlmException
import com.ohmytv.core.llm.LlmMessage
import com.ohmytv.core.llm.LlmRequest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** 一次反思的结论。 */
data class AgentReflection(
    val outcome: AgentOutcome,
    val errorDescription: String? = null,
    /** 仅当界面指纹没有变化时为 true，用于连续无变化计数。 */
    val noChange: Boolean = false,
)

/** 用于比较动作前后界面的稳定指纹。 */
internal data class ObservationFingerprint(
    val packageName: String?,
    val signature: String,
)

internal object ObservationFingerprintBuilder {

    /** 界面没有任何可读节点时无法判断是否变化，调用方不能当成“没有变化”。 */
    fun isUnobservable(observation: Observation): Boolean = when {
        observation.error == UiObservationErrors.NO_ACCESSIBLE_NODES -> true
        // 其他读取失败是真故障，不能当成“观测不到”放过。
        observation.error != null -> false
        else -> observation.flattenNodes().none { node ->
            node.clickable || node.focused ||
                !node.displayText().isNullOrBlank() ||
                !node.contentDescription.isNullOrBlank()
        }
    }

    fun of(observation: Observation, mediaState: MediaState?): ObservationFingerprint {
        val entries = observation.flattenNodes()
            .asSequence()
            .filter { node ->
                node.clickable || node.focused ||
                    !node.displayText().isNullOrBlank() ||
                    !node.contentDescription.isNullOrBlank()
            }
            .map { node ->
                val text = SensitiveTextRedactor.redactNodeText(node.displayText(), node.resourceId)
                    ?: ""
                buildString {
                    append(node.nodeId)
                    append('|')
                    append(text)
                    append('|')
                    append(node.resourceName() ?: "")
                    if (node.clickable) append("|c")
                    if (node.focused) append("|f")
                }
            }
            .distinct()
            .sorted()
            .take(MAX_FINGERPRINT_NODES)
            .toList()
        val media = buildString {
            append(mediaState?.playbackState?.name?.lowercase() ?: "")
            // 音量变化不改变界面结构，但确实改变了设备状态，必须计入指纹。
            mediaState?.volume?.let { append("|volume=").append(it) }
        }
        return ObservationFingerprint(
            packageName = observation.packageName,
            signature = (listOf(observation.packageName ?: "") + entries + media).joinToString("\n"),
        )
    }

    private const val MAX_FINGERPRINT_NODES: Int = 60
}

/**
 * 动作反思。默认使用确定性比较：前后界面指纹、媒体状态和工具结果。
 *
 * A：符合预期；B：进入错误页面，需要返回；C：没有变化或动作失败。
 */
class AgentReflector(
    private val llm: LlmClient? = null,
    private val config: AgentConfig = AgentConfig(),
    private val llmEnabled: Boolean = false,
) {

    suspend fun reflect(
        task: AgentTask,
        before: Observation,
        after: Observation,
        toolResult: AgentToolResult,
        beforeMediaState: MediaState? = null,
        afterMediaState: MediaState? = toolResult.mediaState,
    ): AgentReflection {
        if (llmEnabled && llm != null) {
            val llmReflection = runCatching {
                withTimeout(config.llmTimeoutMs) {
                    reflectWithLlm(task, before, after, toolResult)
                }
            }.getOrNull()
            if (llmReflection != null) {
                return llmReflection
            }
        }
        return reflectDeterministic(before, after, toolResult, beforeMediaState, afterMediaState)
    }

    private fun reflectDeterministic(
        before: Observation,
        after: Observation,
        toolResult: AgentToolResult,
        beforeMediaState: MediaState?,
        afterMediaState: MediaState?,
    ): AgentReflection {
        val beforePrint = ObservationFingerprintBuilder.of(before, beforeMediaState)
        val afterPrint = ObservationFingerprintBuilder.of(after, afterMediaState)
        val changed = beforePrint.signature != afterPrint.signature
        // 自绘界面读不到任何节点，指纹永远相同；这种情况不能当成“没有变化”，
        // 否则任务会在 NO_PROGRESS 保护下提前中止，而唯一可用通道是截图。
        val unobservable = ObservationFingerprintBuilder.isUnobservable(after)

        if (!toolResult.success) {
            return AgentReflection(
                outcome = AgentOutcome.C,
                errorDescription = toolResult.summary,
                noChange = !changed && !unobservable,
            )
        }
        if (toolResult.toolName in NON_MUTATING_TOOLS) {
            // 观测类工具不改变界面，但连续多轮界面完全不变同样说明卡住。
            return AgentReflection(outcome = AgentOutcome.A, noChange = !changed && !unobservable)
        }
        if (after.error != null) {
            // 自绘界面读不到节点属于“观测不到”，不是动作失败；
            // 工具本身成功时按 A 处理，否则 app_guide / screenshot 会被逐次计为失败。
            if (unobservable && toolResult.success) {
                return AgentReflection(outcome = AgentOutcome.A, noChange = false)
            }
            return AgentReflection(
                outcome = AgentOutcome.C,
                errorDescription = after.error,
                noChange = !changed && !unobservable,
            )
        }
        if (!changed) {
            if (unobservable) {
                return AgentReflection(outcome = AgentOutcome.A, noChange = false)
            }
            return AgentReflection(
                outcome = AgentOutcome.C,
                errorDescription = "界面没有变化",
                noChange = true,
            )
        }
        if (hasErrorPage(after) && !hasErrorPage(before)) {
            return AgentReflection(
                outcome = AgentOutcome.B,
                errorDescription = "进入了错误页面，需要返回",
                noChange = false,
            )
        }
        return AgentReflection(outcome = AgentOutcome.A)
    }

    private suspend fun reflectWithLlm(
        task: AgentTask,
        before: Observation,
        after: Observation,
        toolResult: AgentToolResult,
    ): AgentReflection? {
        val client = llm ?: return null
        val response = client.complete(
            LlmRequest(
                messages = listOf(
                    LlmMessage(role = "system", content = AgentPrompts.systemPrompt()),
                    LlmMessage(
                        role = "user",
                        content = AgentPrompts.reflectorPrompt(task, before, after, toolResult),
                    ),
                ),
            ),
        )
        val content = response.message.content ?: return null
        return parseReflection(content)
    }

    private fun parseReflection(content: String): AgentReflection? {
        val json = runCatching { Json.parseToJsonElement(content).jsonObject }.getOrNull()
        val raw = (json?.get("outcome") as? JsonPrimitive)?.content
            ?: OUTCOME_SECTION.find(content)?.groupValues?.getOrNull(1)
            ?: return null
        val outcome = when (raw.trim().uppercase()) {
            "A" -> AgentOutcome.A
            "B" -> AgentOutcome.B
            "C" -> AgentOutcome.C
            else -> return null
        }
        val error = (json?.get("error") as? JsonPrimitive)?.content
            ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        return AgentReflection(
            outcome = outcome,
            errorDescription = SensitiveTextRedactor.redact(error),
            noChange = outcome == AgentOutcome.C,
        )
    }

    private fun hasErrorPage(observation: Observation): Boolean {
        return observation.flattenNodes().any { node ->
            val text = SensitiveTextRedactor.redactNodeText(node.displayText(), node.resourceId)
                ?: return@any false
            text.length <= MAX_ERROR_PAGE_TEXT_LENGTH &&
                ERROR_PAGE_PHRASES.any { it in text.lowercase() }
        }
    }

    private companion object {
        val NON_MUTATING_TOOLS = setOf("observe", "screenshot", "media_state", "wait")
        val OUTCOME_SECTION = Regex("###\\s*Outcome\\s*###\\s*\\n?\\s*([ABC])", RegexOption.IGNORE_CASE)
        val ERROR_PAGE_PHRASES = listOf(
            "加载失败",
            "网络错误",
            "网络异常",
            "连接失败",
            "页面不存在",
            "内容不存在",
            "播放失败",
            "无法播放",
            "请求失败",
            "出错了",
            "系统错误",
        )
        const val MAX_ERROR_PAGE_TEXT_LENGTH: Int = 40
    }
}
