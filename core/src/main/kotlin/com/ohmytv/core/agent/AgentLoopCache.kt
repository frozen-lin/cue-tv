package com.ohmytv.core.agent

import com.ohmytv.core.audit.AuditLogger
import com.ohmytv.core.cache.CachedStep
import com.ohmytv.core.cache.TaskCache
import com.ohmytv.core.cache.TaskCacheEnvironment
import com.ohmytv.core.cache.TaskCacheRecorder
import com.ohmytv.core.cache.TaskCacheReplayResult
import com.ohmytv.core.cache.TaskCacheReplayer
import com.ohmytv.core.cache.TaskIntent
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.time.Clock

/** 快路径尝试结果：未命中、命中或回退慢路径。 */
internal sealed interface CacheAttempt {
    data object Miss : CacheAttempt

    data class Hit(
        val result: AgentResult,
        val steps: List<AgentProgress>,
    ) : CacheAttempt

    data class Fallback(val reason: String) : CacheAttempt
}

/**
 * 查找并回放成功路径缓存。
 *
 * 回放期间每一步都会重新观测、校验锚点和危险动作；任何异常都返回
 * [CacheAttempt.Fallback]，由主循环重新观测后走慢路径，绝不继续盲点。
 */
internal suspend fun tryReplayCachedTask(
    taskCache: TaskCache,
    task: AgentTask,
    environment: TaskCacheEnvironment,
    observation: Observation,
    device: DeviceGateway,
    deadline: Long,
    clock: Clock,
    auditLogger: AuditLogger,
    executeTool: suspend (AgentToolCall, Observation) -> AgentToolResult,
    isActive: () -> Boolean,
    /** 激活插件声明的危险语义，回放时与写入缓存使用同一套判断。 */
    dangerousSemantics: List<DangerousActionSemantics> = emptyList(),
): CacheAttempt {
    val match = taskCache.lookup(task.instruction, environment) ?: return CacheAttempt.Miss
    val replayer = TaskCacheReplayer(
        device = device,
        execute = executeTool,
        auditLogger = auditLogger,
        clock = { clock.nowMillis() },
        dangerousSemantics = dangerousSemantics,
    )
    return when (
        val replay = replayer.replay(
            entry = match.entry,
            variables = match.variables,
            initialObservation = observation,
            isActive = isActive,
            remainingMs = { deadline - clock.nowMillis() },
        )
    ) {
        is TaskCacheReplayResult.Success -> CacheAttempt.Hit(
            result = AgentResult(
                success = true,
                summary = redactAgentText(replay.result.summary) ?: "任务完成",
                steps = replay.steps,
                title = redactAgentText(replay.result.title),
                source = redactAgentText(replay.result.source),
                episode = replay.result.episode,
                playbackState = replay.result.playbackState,
                path = AgentExecutionPath.FAST_PATH_HIT,
            ),
            steps = replay.steps,
        )

        is TaskCacheReplayResult.Fallback -> {
            if (isActive()) {
                taskCache.markFailure(match.entry)
            }
            CacheAttempt.Fallback(replay.reason)
        }
    }
}

/**
 * 慢路径成功后保存轨迹；危险动作、失败步骤、含敏感参数的步骤
 * 以及超过 [TaskCacheRecorder.MAX_STEPS] 的轨迹都不会写入缓存。
 */
internal fun saveSuccessfulTrajectory(
    taskCache: TaskCache,
    taskIntent: TaskIntent?,
    environment: TaskCacheEnvironment?,
    trajectory: List<CachedStep>,
    cacheable: Boolean,
    dangerousEncountered: Boolean,
    terminal: AgentTerminal.Finish,
    observation: Observation,
    mediaState: MediaState?,
    now: Long,
    /** 具备起播/换源能力的工具名，由调用方从工具目录按能力标签计算。 */
    playbackTools: Set<String> = emptySet(),
) {
    if (!cacheable || dangerousEncountered || taskIntent == null || environment == null) {
        return
    }
    if (trajectory.isEmpty() || trajectory.size > TaskCacheRecorder.MAX_STEPS) {
        return
    }
    // 起播步骤使用 {{episode}} 占位符；原意图未指定剧集时补上默认剧集，
    // 这样后续“播放第三集”可以复用同一脚本。
    val needsDefaultEpisode = taskIntent.variables["episode"] == null &&
        trajectory.any { it.toolName in playbackTools }
    val effectiveIntent = if (needsDefaultEpisode) {
        taskIntent.copy(
            variables = taskIntent.variables + ("episode" to (terminal.episode ?: 1).toString()),
        )
    } else {
        taskIntent
    }
    val finalAnchor = TaskCacheRecorder.buildAnchor(
        observation = observation,
        mediaState = mediaState,
        variables = effectiveIntent.variables,
    )
    val result = TaskCacheRecorder.buildResult(
        summary = terminal.summary,
        title = terminal.title,
        source = terminal.source,
        episode = terminal.episode,
        playbackState = mediaState?.playbackState?.name?.lowercase(),
        variables = effectiveIntent.variables,
    )
    val entry = TaskCacheRecorder.buildEntry(
        taskIntent = effectiveIntent,
        environment = environment,
        steps = trajectory,
        finalAnchor = finalAnchor,
        result = result,
        now = now,
    ) ?: return
    // 缓存是优化项，写入失败不能影响已经成功的任务结果。
    runCatching { taskCache.record(entry) }
}
