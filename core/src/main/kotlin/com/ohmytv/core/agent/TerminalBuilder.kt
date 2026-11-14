package com.ohmytv.core.agent

import com.ohmytv.core.device.Observation

/**
 * 把工具的终止语义构造为最终结果。
 *
 * 工具未返回终止语义时返回 null，主循环继续下一步；
 * finish 成功时同步保存可回放轨迹。
 */
internal class TerminalBuilder(
    private val context: AgentExecutionContext,
    /** 具备起播/换源能力的工具名，由 AgentTools 按能力标签计算。 */
    private val playbackTools: Set<String>,
) {

    suspend fun build(call: AgentToolCall, result: AgentToolResult): AgentResult? {
        val terminal = result.terminal ?: return null
        return when (terminal) {
            is AgentTerminal.Finish -> buildFinish(call, terminal)
            is AgentTerminal.Fail -> buildFail(call, terminal, result)
        }
    }

    private suspend fun buildFinish(
        call: AgentToolCall,
        terminal: AgentTerminal.Finish,
    ): AgentResult {
        val outcome = if (terminal.success) AgentOutcome.A else AgentOutcome.C
        context.emit(
            AgentProgress(
                step = context.state.step + 1,
                thought = call.thought,
                toolName = call.name,
                summary = terminal.summary,
                outcome = outcome,
                mediaState = terminal.mediaState,
            ),
        )
        if (terminal.success) {
            saveSuccessfulTrajectory(
                taskCache = context.taskCache,
                taskIntent = context.taskIntent,
                environment = context.environment,
                trajectory = context.trajectory,
                cacheable = context.cacheable,
                dangerousEncountered = context.dangerousEncountered,
                terminal = terminal,
                observation = context.observation ?: Observation(),
                mediaState = terminal.mediaState ?: context.mediaState,
                now = context.clock.nowMillis(),
                playbackTools = playbackTools,
            )
        }
        return AgentResult(
            success = terminal.success,
            summary = terminal.summary,
            errorCode = if (terminal.success) null else AgentErrorCode.TOOL_FAILED,
            error = if (terminal.success) null else terminal.summary,
            steps = context.steps.toList(),
            title = terminal.title,
            source = terminal.source,
            episode = terminal.episode,
            playbackState = terminal.mediaState?.playbackState?.name?.lowercase(),
            path = context.executionPath,
        )
    }

    private suspend fun buildFail(
        call: AgentToolCall,
        terminal: AgentTerminal.Fail,
        result: AgentToolResult,
    ): AgentResult {
        context.emit(
            AgentProgress(
                step = context.state.step + 1,
                thought = call.thought,
                toolName = call.name,
                summary = terminal.reason,
                outcome = AgentOutcome.C,
                mediaState = result.mediaState,
            ),
        )
        return context.failure(terminal.errorCode, terminal.reason)
    }
}
