package com.ohmytv.server.commands
import com.ohmytv.server.DeviceTaskKind
import com.ohmytv.server.TvAgentConfig
import com.ohmytv.server.TvAgentController

import com.ohmytv.core.agent.AgentAnswer
import com.ohmytv.core.agent.AgentConfig
import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationGate
import com.ohmytv.core.agent.AgentConfirmationRequest
import com.ohmytv.core.agent.AgentErrorCode
import com.ohmytv.core.agent.AgentLoop
import com.ohmytv.core.agent.AgentProgress
import com.ohmytv.core.agent.AgentQuestionGate
import com.ohmytv.core.agent.AgentQuestionRequest
import com.ohmytv.core.agent.AgentResult
import com.ohmytv.core.agent.AgentTask
import com.ohmytv.core.agent.AgentTurn
import com.ohmytv.core.agent.CompositeConfirmationGate
import com.ohmytv.core.audit.AuditEvent
import com.ohmytv.core.audit.AuditEventType
import com.ohmytv.core.audit.AuditPath
import com.ohmytv.core.cache.NoOpTaskCache
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.time.Clock
import com.ohmytv.core.vision.LlmVisionClient
import com.ohmytv.protocol.ServerMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.logging.Level
import java.util.logging.Logger

private val logger: Logger = Logger.getLogger(AgentCommandHandler::class.java.name)

private const val MAX_DETAIL_LENGTH: Int = 500

/**
 * 单个 WebSocket 连接的 Agent 慢路径调度。
 *
 * 负责任务互斥、取消、确认门和进度推送；Agent 循环本身在 core 中。
 */
internal class AgentCommandHandler(
    private val controller: TvAgentController,
    private val config: TvAgentConfig,
    private val connectionId: String,
    private val conversationId: String,
    private val clock: Clock,
    private val send: suspend (ServerMessage) -> Unit,
) {
    private var job: Job? = null
    private val cancelled = AtomicBoolean(false)
    private val cancelNoticeSent = AtomicBoolean(false)
    private val remoteConfirmationGate = DeferredConfirmationGate(
        send = send,
        timeoutMs = config.agentConfirmationTimeoutMillis,
    )
    private val confirmationGate = ReportingConfirmationGate(
        delegate = CompositeConfirmationGate(
            remote = remoteConfirmationGate,
            local = controller.localConfirmationGate,
        ),
        onDecision = ::reportConfirmationDecision,
    )
    /** 提问门：暂停任务等待手机回答，超时返回结构化错误。 */
    private val questionGate = DeferredQuestionGate(
        send = send,
        timeoutMs = config.agentQuestionTimeoutMillis,
    )

    fun isActive(): Boolean = job?.isActive == true

    /** 启动一个 Agent 任务；同一连接同一时间只允许一个。 */
    suspend fun start(scope: CoroutineScope, text: String) {
        if (isActive()) {
            send(ServerMessage.Error("已有 Agent 任务正在进行，请稍后再试", "TASK_IN_PROGRESS"))
            return
        }
        if (controller.activeDeviceTask(connectionId) != null) {
            send(ServerMessage.Error("电视正在执行其他任务，请稍后再试", "DEVICE_BUSY"))
            return
        }
        val llm = controller.llmClient
        if (llm == null) {
            controller.updateTaskStatus("error", "LLM 未配置")
            send(
                ServerMessage.Error(
                    "LLM 未配置，请在电视端设置 base_url、api_key 和 model",
                    AgentErrorCode.LLM_NOT_CONFIGURED.name,
                ),
            )
            return
        }
        val device = controller.deviceGateway
        if (device == null) {
            controller.updateTaskStatus("error", "设备控制通道未初始化")
            send(
                ServerMessage.Error(
                    "设备控制通道未初始化，请重新启动电视端应用",
                    AgentErrorCode.DEVICE_UNAVAILABLE.name,
                ),
            )
            return
        }
        if (!controller.acquireDeviceTask(connectionId, DeviceTaskKind.AGENT)) {
            send(ServerMessage.Error("电视正在执行其他任务，请稍后再试", "DEVICE_BUSY"))
            return
        }

        cancelled.set(false)
        cancelNoticeSent.set(false)
        val task = AgentTask(
            instruction = text,
            conversationId = conversationId,
            startedAt = clock.nowMillis(),
            limits = agentConfig(),
            conversationHistory = controller.agentHistory(conversationId),
        )
        val runningDetail = "Agent 正在执行：${redact(text)}"
        if (controller.isControlOwner(connectionId)) {
            controller.updateTaskStatus("running", runningDetail)
        }
        send(ServerMessage.State(state = "running", detail = runningDetail))
        val startedJob = scope.launch {
            runTask(task, llm, device)
        }
        startedJob.invokeOnCompletion {
            controller.releaseDeviceTask(connectionId, DeviceTaskKind.AGENT)
            if (job === startedJob) {
                job = null
            }
        }
        job = startedJob
    }

    /** 取消当前任务；取消后不再执行任何新动作。 */
    suspend fun cancel() {
        val active = job?.isActive == true
        cancelled.set(true)
        if (controller.isControlOwner(connectionId)) {
            controller.updateTaskStatus("cancelled", "任务已取消")
        }
        if (active) {
            cancelNoticeSent.set(true)
            runCatching { send(ServerMessage.State(state = "cancelled", detail = "任务已取消")) }
            job?.cancel()
        } else {
            runCatching {
                send(ServerMessage.State(state = "cancelled", detail = "当前没有进行中的任务"))
            }
        }
    }

    /** 连接断开时静默取消，不再尝试向已关闭的会话发送消息。 */
    fun dispose() {
        val active = job?.isActive == true
        val ownsControl = controller.isControlOwner(connectionId)
        cancelled.set(true)
        job?.cancel()
        job = null
        controller.releaseDeviceTask(connectionId, DeviceTaskKind.AGENT)
        if (active && ownsControl) {
            controller.updateTaskStatus("cancelled", "连接已断开，任务已取消")
        }
    }

    /** 回传手机确认结果；返回 false 表示没有匹配的待确认项。 */
    suspend fun confirm(id: String, approved: Boolean): Boolean =
        remoteConfirmationGate.resolve(id, approved)

    /** 回传用户回答；返回 false 表示没有匹配的待回答提问。 */
    suspend fun answer(id: String, answer: String): Boolean = questionGate.resolve(id, answer)

    /** 把最终确认结果推送给手机网页，并记录审计。 */
    private suspend fun reportConfirmationDecision(
        request: AgentConfirmationRequest,
        decision: AgentConfirmationDecision,
    ) {
        try {
            send(
                ServerMessage.ConfirmResult(
                    id = request.id,
                    result = decision.name.lowercase(),
                    approved = decision == AgentConfirmationDecision.APPROVED,
                    action = request.action,
                ),
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // 连接已断开时不再尝试推送，任务结果不受影响。
        }
    }

    private suspend fun runTask(task: AgentTask, llm: LlmClient, device: DeviceGateway) {
        val result = try {
            val loop = AgentLoop(
                device = device,
                llm = llm,
                clock = clock,
                search = controller.searchGateway,
                playback = controller.playbackRunner,
                targetPackageName = config.targetPackageName,
                deniedLaunchPackages = config.deniedLaunchPackages,
                installedApps = controller.installedApps,
                confirmationGate = confirmationGate,
                // 控制权被同会话新连接接管后，旧连接必须立即停止操作电视。
                isCancelled = { cancelled.get() || !controller.isControlOwner(connectionId) },
                onProgress = { progress -> sendProgress(progress) },
                taskCache = if (config.cacheEnabled) {
                    controller.taskCache ?: NoOpTaskCache
                } else {
                    NoOpTaskCache
                },
                targetAppVersion = controller.targetAppVersion,
                auditLogger = controller.auditLogger,
                // 未显式注入视觉实现时，直接复用当前对话模型解析截图。
                visionClient = controller.visionClient ?: LlmVisionClient(llm),
                questionGate = questionGate,
                activePlugin = controller.activeAppPlugin,
                activePlugins = controller.activeAppPlugins.map { it.plugin },
            )
            loop.run(task)
        } catch (error: CancellationException) {
            if (!cancelNoticeSent.get()) {
                runCatching {
                    send(ServerMessage.State(state = "cancelled", detail = "任务已取消"))
                }
            }
            throw error
        } catch (error: Exception) {
            logger.log(Level.WARNING, "Agent 任务执行失败", error)
            controller.auditLogger.log(
                AuditEvent(
                    timestampMs = clock.nowMillis(),
                    path = AuditPath.SLOW,
                    type = AuditEventType.ERROR,
                    resultSummary = "Agent 执行失败",
                    success = false,
                    detail = error.javaClass.simpleName,
                ),
            )
            AgentResult(
                success = false,
                summary = "Agent 执行失败",
                errorCode = AgentErrorCode.INTERNAL_ERROR,
                error = "Agent 执行失败",
            )
        }

        controller.recordAgentTurn(
            conversationId,
            AgentTurn(
                instruction = task.instruction,
                summary = result.summary,
                success = result.success,
                title = result.title,
                source = result.source,
                episode = result.episode,
                playbackState = result.playbackState,
            ),
        )

        // 控制权被同会话新连接接管后，旧任务的结果不能覆盖新连接的任务状态。
        val ownsControl = controller.isControlOwner(connectionId)
        when {
            result.errorCode == AgentErrorCode.CANCELLED -> {
                if (ownsControl) {
                    controller.updateTaskStatus("cancelled", redact(result.summary))
                }
                if (cancelNoticeSent.compareAndSet(false, true)) {
                    runCatching {
                        send(ServerMessage.State(state = "cancelled", detail = result.summary))
                    }
                }
            }

            result.success -> {
                if (ownsControl) {
                    controller.updateTaskStatus("done", redact(result.summary))
                }
                send(ServerMessage.TaskDone(redact(result.summary)))
            }

            else -> {
                if (ownsControl) {
                    controller.updateTaskStatus("error", redact(result.error ?: result.summary))
                }
                send(
                    ServerMessage.Error(
                        message = redact(result.error ?: result.summary),
                        code = result.errorCode?.name,
                    ),
                )
            }
        }
    }

    private suspend fun sendProgress(progress: AgentProgress) {
        send(
            ServerMessage.AgentStep(
                step = progress.step,
                thought = redactNullable(progress.thought),
                tool = progress.toolName,
                summary = redactNullable(progress.summary),
                outcome = progress.outcome?.name,
                mediaState = progress.mediaState?.toDto(),
                path = progress.path?.wireValue,
                cacheStatus = progress.cacheStatus?.wireValue,
            ),
        )
        val tool = progress.toolName ?: "未知动作"
        val summary = redactNullable(progress.summary) ?: ""
        send(
            ServerMessage.State(
                state = "running",
                detail = "第 ${progress.step} 步：$tool${if (summary.isBlank()) "" else " · $summary"}",
            ),
        )
    }

    private fun agentConfig(): AgentConfig = AgentConfig(
        maxSteps = config.agentMaxSteps,
        totalTimeoutMs = config.agentTimeoutMillis,
        maxConsecutiveNoChange = config.agentMaxConsecutiveNoChange,
        maxConsecutiveFailure = config.agentMaxConsecutiveFailure,
        llmTimeoutMs = config.agentLlmTimeoutMillis,
        confirmationTimeoutMs = config.agentConfirmationTimeoutMillis,
        plannerEnabled = config.agentPlannerEnabled,
        notetakerEnabled = config.agentNotetakerEnabled,
    )

    private fun redact(text: String?): String =
        SensitiveTextRedactor.redact(text).orEmpty().take(MAX_DETAIL_LENGTH)

    private fun redactNullable(text: String?): String? =
        SensitiveTextRedactor.redact(text)?.take(MAX_DETAIL_LENGTH)
}

/**
 * 通过 `confirm_request` 等待手机确认的挂起门。
 * 超时或连接断开时默认拒绝。
 */
internal class DeferredConfirmationGate(
    private val send: suspend (ServerMessage) -> Unit,
    private val timeoutMs: Long,
) : AgentConfirmationGate {
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    override suspend fun requestConfirmation(request: AgentConfirmationRequest): Boolean =
        requestDecision(request) == AgentConfirmationDecision.APPROVED

    override suspend fun requestDecision(
        request: AgentConfirmationRequest,
    ): AgentConfirmationDecision {
        val deferred = CompletableDeferred<Boolean>()
        pending[request.id] = deferred
        return try {
            send(
                ServerMessage.ConfirmRequest(
                    id = request.id,
                    action = request.action,
                    reason = request.reason,
                ),
            )
            when (withTimeoutOrNull(timeoutMs) { deferred.await() }) {
                null -> AgentConfirmationDecision.TIMEOUT
                true -> AgentConfirmationDecision.APPROVED
                false -> AgentConfirmationDecision.DENIED
            }
        } finally {
            pending.remove(request.id)
        }
    }

    /** 返回 false 表示没有匹配的待确认项。 */
    fun resolve(id: String, approved: Boolean): Boolean {
        val deferred = pending[id] ?: return false
        return deferred.complete(approved)
    }
}

/**
 * 在确认门返回后把最终结果回传网页。
 *
 * 只有这里负责发送 `confirm_result`，避免本地确认层和手机确认同时返回时重复推送。
 */
private class ReportingConfirmationGate(
    private val delegate: AgentConfirmationGate,
    private val onDecision: suspend (AgentConfirmationRequest, AgentConfirmationDecision) -> Unit,
) : AgentConfirmationGate {

    override suspend fun requestConfirmation(request: AgentConfirmationRequest): Boolean =
        requestDecision(request) == AgentConfirmationDecision.APPROVED

    override suspend fun requestDecision(
        request: AgentConfirmationRequest,
    ): AgentConfirmationDecision {
        val decision = delegate.requestDecision(request)
        onDecision(request, decision)
        return decision
    }
}

/**
 * 通过 `question_request` 暂停任务等待用户回答。
 * 超时或连接断开时返回 [AgentAnswer.Timeout]，由 Agent 转成结构化错误。
 */
internal class DeferredQuestionGate(
    private val send: suspend (ServerMessage) -> Unit,
    private val timeoutMs: Long,
) : AgentQuestionGate {
    private val pending = ConcurrentHashMap<String, CompletableDeferred<String>>()

    override suspend fun ask(request: AgentQuestionRequest): AgentAnswer {
        val deferred = CompletableDeferred<String>()
        pending[request.id] = deferred
        return try {
            send(
                ServerMessage.QuestionRequest(
                    id = request.id,
                    question = request.question,
                    defaultValue = request.defaultValue,
                ),
            )
            when (val answer = withTimeoutOrNull(timeoutMs) { deferred.await() }) {
                null -> AgentAnswer.Timeout
                else -> AgentAnswer.Answered(answer)
            }
        } finally {
            pending.remove(request.id)
        }
    }

    /** 返回 false 表示没有匹配的待回答提问。 */
    fun resolve(id: String, answer: String): Boolean {
        val deferred = pending[id] ?: return false
        return deferred.complete(answer)
    }
}
