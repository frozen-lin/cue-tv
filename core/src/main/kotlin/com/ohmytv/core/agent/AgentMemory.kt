package com.ohmytv.core.agent

import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes

/** 观测历史压缩和状态更新。所有函数都返回新状态。 */
class AgentMemory(private val config: AgentConfig) {

    /**
     * 追加一条观测。最近 [AgentConfig.maxObservationHistory] 条保留全文，
     * 更早的压缩成摘要，避免提示词无限增长。
     */
    fun recordObservation(
        state: AgentState,
        observation: Observation,
        mediaState: MediaState?,
    ): AgentState {
        val all = state.observations + observation
        val allMedia = state.observationMediaStates + mediaState
        if (all.size <= config.maxObservationHistory) {
            return state.copy(
                observations = all,
                observationMediaStates = allMedia,
            )
        }
        val overflow = all.size - config.maxObservationHistory
        val older = all.take(overflow)
        val olderMedia = allMedia.take(overflow)
        val appended = older.mapIndexed { index, item ->
            ObservationDigest.of(item, olderMedia.getOrNull(index))
        }.joinToString("\n")
        val summary = listOfNotNull(state.observationSummary, appended)
            .filter { it.isNotBlank() }
            .joinToString("\n")
            .takeLast(MAX_OBSERVATION_SUMMARY_LENGTH)
        return state.copy(
            observations = all.takeLast(config.maxObservationHistory),
            observationMediaStates = allMedia.takeLast(config.maxObservationHistory),
            observationSummary = summary,
        )
    }

    /** 记录一步动作、反思结果和笔记，并更新连续无变化/失败计数。 */
    fun recordStep(
        state: AgentState,
        record: AgentActionRecord,
        outcome: AgentOutcome,
        errorDescription: String?,
        summary: String,
        notes: List<String>,
        noChange: Boolean,
        deniedActionSignatures: Set<String> = state.deniedActionSignatures,
    ): AgentState {
        val outcomes = (state.actionOutcomes + outcome).takeLast(MAX_OUTCOME_HISTORY)
        val failureSignature = if (outcome == AgentOutcome.A) {
            null
        } else {
            failureSignature(record, errorDescription)
        }
        val failures = when {
            outcome == AgentOutcome.A -> 0
            failureSignature != null && failureSignature == state.lastFailureSignature ->
                state.consecutiveFailure + 1

            else -> 1
        }
        val noChangeCount = if (noChange) state.consecutiveNoChange + 1 else 0
        val errors = if (errorDescription.isNullOrBlank()) {
            state.errorDescriptions
        } else {
            (state.errorDescriptions + SensitiveTextRedactor.redact(errorDescription))
                .filterNotNull()
                .takeLast(MAX_ERROR_HISTORY)
        }
        return state.copy(
            actionHistory = (state.actionHistory + record).takeLast(config.maxActionHistory),
            summaryHistory = (state.summaryHistory + summary).takeLast(MAX_SUMMARY_HISTORY),
            actionOutcomes = outcomes,
            errorDescriptions = errors,
            lastAction = record,
            importantNotes = notes.takeLast(config.maxNotes),
            consecutiveNoChange = noChangeCount,
            consecutiveFailure = failures,
            lastFailureSignature = failureSignature,
            step = record.step,
            deniedActionSignatures = deniedActionSignatures,
            needsReplan = outcomes.takeLast(REPLAN_OUTCOME_WINDOW).count { it != AgentOutcome.A } >=
                REPLAN_OUTCOME_WINDOW,
        )
    }

    /** 失败签名由工具名和错误文本组成，只有同类失败才连续累加。 */
    private fun failureSignature(record: AgentActionRecord, errorDescription: String?): String {
        val reason = (errorDescription ?: record.resultSummary)
            .trim()
            .take(MAX_FAILURE_SIGNATURE_LENGTH)
        return "${record.toolName}:$reason"
    }

    private companion object {
        const val MAX_OBSERVATION_SUMMARY_LENGTH: Int = 2_000
        const val MAX_OUTCOME_HISTORY: Int = 20
        const val MAX_ERROR_HISTORY: Int = 10
        const val MAX_SUMMARY_HISTORY: Int = 20
        const val MAX_FAILURE_SIGNATURE_LENGTH: Int = 120
        const val REPLAN_OUTCOME_WINDOW: Int = 2
    }
}

/** 把观测压缩成一行摘要，不包含播放地址和凭证。 */
internal object ObservationDigest {

    fun of(observation: Observation, mediaState: MediaState?): String {
        val texts = observation.flattenNodes()
            .asSequence()
            .mapNotNull { node ->
                SensitiveTextRedactor.redactNodeText(node.displayText(), node.resourceId)
            }
            .filter { it.isNotBlank() }
            .distinct()
            .take(MAX_TEXTS)
            .toList()
        val focused = observation.flattenNodes().firstOrNull { it.focused }
            ?.let { SensitiveTextRedactor.redactNodeText(it.displayText(), it.resourceId) }
        return buildString {
            append("包名=${observation.packageName ?: "未知"}")
            if (texts.isNotEmpty()) {
                append("；文本=${texts.joinToString("/")}")
            }
            if (!focused.isNullOrBlank()) {
                append("；焦点=$focused")
            }
            mediaState?.let { append("；播放=${it.playbackState.name.lowercase()}") }
        }.take(MAX_LINE_LENGTH)
    }

    private const val MAX_TEXTS: Int = 8
    private const val MAX_LINE_LENGTH: Int = 220
}
