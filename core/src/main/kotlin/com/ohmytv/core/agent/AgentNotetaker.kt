package com.ohmytv.core.agent

import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.LlmException
import com.ohmytv.core.llm.LlmMessage
import com.ohmytv.core.llm.LlmRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Notetaker：只在 outcome=A 时调用，把当前界面中值得记住的事实合并进笔记。
 *
 * 默认关闭以控制成本；关闭时直接返回旧笔记。失败不会影响主任务。
 */
class AgentNotetaker(
    private val llm: LlmClient? = null,
    private val config: AgentConfig = AgentConfig(),
    private val enabled: Boolean = false,
) {

    suspend fun take(
        task: AgentTask,
        state: AgentState,
        observation: Observation,
        toolResult: AgentToolResult,
    ): List<String> {
        if (!enabled || llm == null) {
            return state.importantNotes
        }
        val response = try {
            withTimeout(config.llmTimeoutMs) {
                llm.complete(
                    LlmRequest(
                        messages = listOf(
                            LlmMessage(role = "system", content = AgentPrompts.systemPrompt()),
                            LlmMessage(
                                role = "user",
                                content = AgentPrompts.notetakerPrompt(
                                    task,
                                    state,
                                    observation,
                                    toolResult,
                                ),
                            ),
                        ),
                    ),
                )
            }
        } catch (error: TimeoutCancellationException) {
            // 笔记是可选增强，超时不应把已成功的任务标记为取消。
            return state.importantNotes
        } catch (error: CancellationException) {
            throw error
        } catch (_: LlmException) {
            return state.importantNotes
        } catch (_: Exception) {
            return state.importantNotes
        }
        val content = response.message.content ?: return state.importantNotes
        val newNotes = parseNotes(content)
        if (newNotes.isEmpty()) {
            return state.importantNotes
        }
        return mergeNotes(state.importantNotes, newNotes)
    }

    private fun parseNotes(content: String): List<String> {
        val json = runCatching { Json.parseToJsonElement(content.trim()).jsonObject }.getOrNull()
        if (json != null) {
            val array = json["notes"] as? JsonArray
            if (array != null) {
                return array.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    .mapNotNull { sanitize(it) }
            }
            val single = (json["note"] as? JsonPrimitive)?.contentOrNull
            if (!single.isNullOrBlank()) {
                return listOfNotNull(sanitize(single))
            }
        }
        val section = NOTES_SECTION.find(content)?.groupValues?.getOrNull(1)
            ?: return emptyList()
        return section.lineSequence()
            .map { it.trim().trimStart('-', '*', '•').trim() }
            .filter { it.isNotEmpty() && !it.equals("None", ignoreCase = true) }
            .mapNotNull { sanitize(it) }
            .toList()
    }

    private fun mergeNotes(existing: List<String>, additions: List<String>): List<String> {
        val seen = mutableSetOf<String>()
        val merged = mutableListOf<String>()
        (existing + additions).forEach { note ->
            val key = note.trim().lowercase()
            if (key.isNotEmpty() && seen.add(key)) {
                merged += note
            }
        }
        return merged.takeLast(config.maxNotes)
    }

    private fun sanitize(text: String?): String? {
        val redacted = SensitiveTextRedactor.redact(text) ?: return null
        if (redacted.length <= MAX_NOTE_LENGTH) {
            return redacted
        }
        return redacted.take(MAX_NOTE_LENGTH) + "…"
    }

    private companion object {
        const val MAX_NOTE_LENGTH: Int = 200
        val NOTES_SECTION = Regex(
            "###\\s*Important Notes\\s*###\\s*(.*)",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    }
}
