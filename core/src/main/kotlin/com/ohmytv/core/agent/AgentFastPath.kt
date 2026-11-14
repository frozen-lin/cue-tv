package com.ohmytv.core.agent

/**
 * 快路径：查找并回放成功路径缓存。
 *
 * 返回 null 表示未命中或已回退慢路径（上下文已恢复到当前真实界面）；
 * 返回结果表示任务已结束。回放失败时必须重新观测，不能沿用旧快照。
 */
internal class AgentFastPath(
    private val context: AgentExecutionContext,
    private val tools: AgentTools,
) {

    suspend fun attempt(): AgentResult? {
        if (!context.cacheEnabled) {
            return null
        }
        val environment = context.environment ?: return null
        val observation = context.observation ?: return null
        if (context.cancellationRequested()) {
            return context.cancelled()
        }

        return when (
            val attempt = tryReplayCachedTask(
                taskCache = context.taskCache,
                task = context.task,
                environment = environment,
                observation = observation,
                device = context.device,
                deadline = context.deadline,
                clock = context.clock,
                auditLogger = context.auditLogger,
                executeTool = { call, current -> tools.execute(call, current) },
                isActive = { !context.isCancelled() },
                dangerousSemantics = tools.dangerousSemantics,
            )
        ) {
            CacheAttempt.Miss -> null

            is CacheAttempt.Hit -> {
                context.executionPath = AgentExecutionPath.FAST_PATH_HIT
                context.logTaskStart()
                attempt.steps.forEach { context.emit(it) }
                attempt.result
            }

            is CacheAttempt.Fallback -> {
                context.executionPath = AgentExecutionPath.FAST_PATH_FALLBACK
                context.logTaskStart()
                context.emit(
                    AgentProgress(
                        step = 0,
                        toolName = "cache",
                        summary = context.redact("快路径回放失败，已回退慢路径：${attempt.reason}"),
                        outcome = AgentOutcome.C,
                        path = AgentExecutionPath.FAST_PATH_FALLBACK,
                    ),
                )
                val recovered = context.safeObserve()
                if (recovered == null || recovered.error != null) {
                    return context.failure(
                        AgentErrorCode.DEVICE_UNAVAILABLE,
                        "快路径回退后无法读取电视界面",
                    )
                }
                context.observation = recovered
                context.mediaState = context.safeMediaState()
                context.state = context.memory.recordObservation(
                    context.state,
                    recovered,
                    context.mediaState,
                )
                null
            }
        }
    }
}
