package com.ohmytv.core.agent

import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 非终止工具结果的后处理：反思、记忆、进度与恢复标记。
 *
 * 只打开应用时不需要界面结果，保持无观测让 LLM 直接决定是否结束；
 * 其余情况在动作后重新观测并做确定性或 LLM 反思。
 */
internal class StepPostProcessor(
    private val context: AgentExecutionContext,
    private val reflector: AgentReflector,
    private val notetaker: AgentNotetaker,
    private val tools: AgentTools,
) {

    suspend fun process(call: AgentToolCall, result: AgentToolResult) {
        val launchWithoutObservation = call.name == LAUNCH_APP_NAME &&
            context.observation == null &&
            result.observation == null
        // 启动类动作已由工具校验前台包名：动作后界面读不到时不判动作失败，
        // 部分电视应用首页是 Surface 渲染，dump 不到节点属正常现象。
        val launchSucceeded = call.name == LAUNCH_APP_NAME && result.success

        val after: Observation
        val afterMedia: MediaState?
        val reflection: AgentReflection
        if (launchWithoutObservation) {
            after = Observation()
            afterMedia = result.mediaState
            reflection = if (result.success) {
                AgentReflection(outcome = AgentOutcome.A)
            } else {
                AgentReflection(outcome = AgentOutcome.C, errorDescription = result.summary)
            }
        } else {
            after = result.observation
                ?: context.safeObserve()
                ?: context.observation?.copy(error = "动作后读取界面失败")
                ?: Observation(error = "动作后读取界面失败")
            afterMedia = result.mediaState ?: context.safeMediaState()
            reflection = if (launchSucceeded && after.error != null) {
                AgentReflection(outcome = AgentOutcome.A, noChange = true)
            } else {
                reflector.reflect(
                    task = context.task,
                    before = context.observation ?: Observation(),
                    after = after,
                    toolResult = result,
                    beforeMediaState = context.mediaState,
                    afterMediaState = afterMedia,
                )
            }
        }

        if (!result.success || reflection.outcome != AgentOutcome.A) {
            // 只缓存每一步都成功且符合预期的干净轨迹。
            context.cacheable = false
        }
        val notes = if (reflection.outcome == AgentOutcome.A && context.limits.notetakerEnabled) {
            notetaker.take(context.task, context.state, after, result)
        } else {
            context.state.importantNotes
        }
        context.state = context.memory.recordStep(
            state = context.state,
            record = AgentActionRecord(
                step = context.state.step + 1,
                toolName = call.name,
                argumentsSummary = tools.argumentsSummary(call),
                resultSummary = result.summary,
                success = result.success,
            ),
            outcome = reflection.outcome,
            errorDescription = reflection.errorDescription,
            summary = result.summary,
            notes = notes,
            noChange = reflection.noChange,
        )
        if (!launchWithoutObservation) {
            context.state = context.memory.recordObservation(context.state, after, afterMedia)
            context.observation = after
        }
        context.mediaState = afterMedia
        if (reflection.outcome == AgentOutcome.B && !isBackAction(call)) {
            context.pendingRecovery = BACK_RECOVERY
        }
        context.emit(
            AgentProgress(
                step = context.state.step,
                thought = call.thought,
                toolName = call.name,
                summary = result.summary,
                outcome = reflection.outcome,
                mediaState = afterMedia,
            ),
        )
    }

    private fun isBackAction(call: AgentToolCall): Boolean {
        if (call.name != "press_key") {
            return false
        }
        val key = (call.arguments["key"] as? JsonPrimitive)?.content
        return key.equals("BACK", ignoreCase = true)
    }

    private companion object {
        const val LAUNCH_APP_NAME: String = "launch_app"
        val BACK_RECOVERY = AgentToolCall(
            name = "press_key",
            arguments = buildJsonObject {
                put("key", "BACK")
                put("count", 1)
            },
        )
    }
}
