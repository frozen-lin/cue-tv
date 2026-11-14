package com.ohmytv.core.agent

import com.ohmytv.core.cache.TaskCacheRecorder

/**
 * 把可缓存的工具调用写入轨迹。
 *
 * 含敏感参数、没有观测或无法安全定位的步骤会把整条轨迹标记为不可缓存，
 * 保证快路径只回放干净轨迹。
 */
internal class TrajectoryRecorder(
    private val context: AgentExecutionContext,
    /** 具备起播/换源能力的工具名，由 AgentTools 按能力标签计算。 */
    private val playbackTools: Set<String>,
) {

    fun record(call: AgentToolCall) {
        if (!context.cacheable) {
            return
        }
        if (TaskCacheRecorder.isIgnored(call.name) || TaskCacheRecorder.isTerminal(call.name)) {
            return
        }
        val cachedStep = context.observation?.let { current ->
            TaskCacheRecorder.buildStep(
                call = call,
                observation = current,
                mediaState = context.mediaState,
                screenSize = context.status.screenSize,
                variables = context.taskIntent?.variables.orEmpty(),
                playbackTools = playbackTools,
            )
        }
        if (cachedStep == null) {
            context.cacheable = false
        } else {
            context.trajectory += cachedStep
        }
    }
}
