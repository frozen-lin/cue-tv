package com.ohmytv.core.agent

import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.LlmMessage
import com.ohmytv.core.llm.LlmRequest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** Manager 的规划结果。 */
data class AgentPlan(
    val thought: String? = null,
    val completed: List<String> = emptyList(),
    val plan: List<String> = emptyList(),
)

/**
 * Manager：首次规划和重规划。
 *
 * 输出优先解析 JSON，兼容 MobileAgent 风格的 `### Plan ###` 纯文本。
 * 解析失败时保留当前计划，不因此中断任务。
 */
class AgentPlanner(
    private val llm: LlmClient,
    private val config: AgentConfig = AgentConfig(),
    private val enabled: Boolean = true,
) {

    suspend fun plan(task: AgentTask, state: AgentState, forceReplan: Boolean = false): AgentPlan {
        if (!enabled) {
            return AgentPlan(
                thought = state.planThought,
                completed = state.completedPlan,
                plan = state.plan.ifEmpty { listOf(task.instruction) },
            )
        }
        val response = withTimeout(config.llmTimeoutMs) {
            llm.complete(
                LlmRequest(
                    messages = listOf(
                        LlmMessage(role = "system", content = AgentPrompts.systemPrompt()),
                        LlmMessage(role = "user", content = AgentPrompts.managerPrompt(task, state)),
                    ),
                ),
            )
        }
        val content = response.message.content
            ?: return fallback(task, state, forceReplan)
        return parse(content, task, state)
            ?: fallback(task, state, forceReplan)
    }

    private fun parse(content: String, task: AgentTask, state: AgentState): AgentPlan? {
        val json = runCatching { Json.parseToJsonElement(content.trim()).jsonObject }.getOrNull()
        if (json != null) {
            return fromJson(json, state)
        }
        val array = runCatching { Json.parseToJsonElement(content.trim()).jsonArray }.getOrNull()
        if (array != null) {
            val plan = array.toStringList()
            return if (plan.isEmpty()) null else AgentPlan(plan = plan)
        }
        val thought = section(content, THOUGHT_SECTION)
        val completed = section(content, COMPLETED_SECTION)?.toPlanLines().orEmpty()
        val plan = section(content, PLAN_SECTION)?.toPlanLines().orEmpty()
        if (thought == null && completed.isEmpty() && plan.isEmpty()) {
            return null
        }
        return AgentPlan(
            thought = sanitize(thought),
            completed = if (completed.isEmpty()) state.completedPlan else completed,
            plan = if (plan.isEmpty()) state.plan else plan,
        )
    }

    private fun fromJson(json: JsonObject, state: AgentState): AgentPlan? {
        val thought = (json["thought"] as? JsonPrimitive)?.contentOrNull
        val completed = (json["completed"] as? JsonArray)?.toStringList()
        val plan = (json["plan"] as? JsonArray)?.toStringList()
        if (thought == null && completed.isNullOrEmpty() && plan.isNullOrEmpty()) {
            return null
        }
        return AgentPlan(
            thought = sanitize(thought),
            completed = completed?.takeIf { it.isNotEmpty() } ?: state.completedPlan,
            plan = plan?.takeIf { it.isNotEmpty() } ?: state.plan,
        )
    }

    private fun fallback(task: AgentTask, state: AgentState, forceReplan: Boolean): AgentPlan {
        val plan = state.plan.ifEmpty { listOf(task.instruction) }
        return AgentPlan(
            thought = if (forceReplan) "重新规划失败，沿用当前计划" else state.planThought,
            completed = state.completedPlan,
            plan = plan,
        )
    }

    private fun JsonArray.toStringList(): List<String> = mapNotNull { element ->
        (element as? JsonPrimitive)?.contentOrNull
    }.mapNotNull { sanitize(it) }.take(MAX_PLAN_ITEMS)

    private fun String.toPlanLines(): List<String> = lineSequence()
        .map { it.trim().trimStart('-', '*', '•').trim() }
        .map { it.replace(LEADING_NUMBER, "").trim() }
        .filter { it.isNotEmpty() }
        .mapNotNull { sanitize(it) }
        .take(MAX_PLAN_ITEMS)
        .toList()

    private fun section(content: String, pattern: Regex): String? =
        pattern.find(content)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }

    private fun sanitize(text: String?): String? {
        val redacted = SensitiveTextRedactor.redact(text) ?: return null
        return if (redacted.length <= MAX_ITEM_LENGTH) redacted else redacted.take(MAX_ITEM_LENGTH) + "…"
    }

    private companion object {
        const val MAX_PLAN_ITEMS: Int = 10
        const val MAX_ITEM_LENGTH: Int = 200
        val LEADING_NUMBER = Regex("^\\d+[.、)]\\s*")
        val THOUGHT_SECTION = Regex(
            "###\\s*Thought\\s*###\\s*(.*?)(?=###|$)",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val COMPLETED_SECTION = Regex(
            "###\\s*Historical Operations\\s*###\\s*(.*?)(?=###|$)",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val PLAN_SECTION = Regex(
            "###\\s*Plan\\s*###\\s*(.*)",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    }
}
