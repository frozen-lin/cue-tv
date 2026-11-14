package com.ohmytv.core.agent

import com.ohmytv.core.audit.AuditEvent
import com.ohmytv.core.audit.AuditEventType
import com.ohmytv.core.audit.AuditLogger
import com.ohmytv.core.audit.AuditPath
import com.ohmytv.core.cache.CachedStep
import com.ohmytv.core.cache.TaskCache
import com.ohmytv.core.cache.TaskCacheEnvironment
import com.ohmytv.core.cache.TaskIntent
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.DeviceStatus
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmException
import com.ohmytv.core.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * 单次任务执行期间的可变上下文。
 *
 * 主循环的各 handler 通过它共享观测、状态、轨迹和进度，避免这些变量
 * 散落在 AgentLoop 的局部作用域里；执行路径与任务开始标记也集中在此，
 * 保证审计事件使用同一路径真源。
 */
internal class AgentExecutionContext(
    val task: AgentTask,
    val limits: AgentConfig,
    val memory: AgentMemory,
    val device: DeviceGateway,
    val clock: Clock,
    val deadline: Long,
    val status: DeviceStatus,
    val taskCache: TaskCache,
    val cacheEnabled: Boolean,
    val taskIntent: TaskIntent?,
    val auditLogger: AuditLogger,
    val isCancelled: () -> Boolean,
    val onProgress: suspend (AgentProgress) -> Unit,
) {
    /** 快路径环境指纹；慢路径下由主循环填充。 */
    var environment: TaskCacheEnvironment? = null

    val steps = mutableListOf<AgentProgress>()
    val trajectory = mutableListOf<CachedStep>()

    var observation: Observation? = null
    var mediaState: MediaState? = null
    var state: AgentState = AgentState()
    var pendingRecovery: AgentToolCall? = null
    var popupCloseCount: Int = 0
    var cacheable: Boolean = false
    var dangerousEncountered: Boolean = false
    var executionPath: AgentExecutionPath = AgentExecutionPath.SLOW_PATH
    var taskStartLogged: Boolean = false

    fun currentAuditPath(): AuditPath = when (executionPath) {
        AgentExecutionPath.FAST_PATH_HIT -> AuditPath.FAST
        AgentExecutionPath.FAST_PATH_FALLBACK,
        AgentExecutionPath.SLOW_PATH,
        -> AuditPath.SLOW
    }

    /** 按实际执行路径记录一次任务开始，避免快路径被误标为慢路径。 */
    fun logTaskStart() {
        if (taskStartLogged) {
            return
        }
        taskStartLogged = true
        auditLogger.log(
            AuditEvent(
                timestampMs = clock.nowMillis(),
                path = currentAuditPath(),
                type = AuditEventType.TASK_START,
                detail = task.instruction,
            ),
        )
    }

    fun failure(code: AgentErrorCode, message: String): AgentResult =
        agentFailure(code, message, steps, executionPath)

    fun cancelled(): AgentResult = agentCancelled(steps, executionPath)

    fun llmFailure(error: LlmException): AgentResult = agentLlmFailure(error, steps, executionPath)

    fun redact(text: String?): String? = redactAgentText(text)

    /** 追加进度并补上当前执行路径，再推送给调用方。 */
    suspend fun emit(progress: AgentProgress) {
        val withPath = progress.copy(path = progress.path ?: executionPath)
        steps += withPath
        onProgress(withPath)
    }

    suspend fun safeObserve(): Observation? = try {
        device.observe()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    suspend fun safeMediaState(): MediaState? = try {
        device.mediaState()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    /** 取消优先于一切动作；同时抛出协程取消异常让上层感知。 */
    suspend fun cancellationRequested(): Boolean {
        if (isCancelled()) {
            return true
        }
        currentCoroutineContext().ensureActive()
        return false
    }
}
