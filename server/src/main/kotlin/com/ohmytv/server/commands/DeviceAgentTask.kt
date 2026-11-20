package com.ohmytv.server.commands
import com.ohmytv.server.DeviceTaskKind
import com.ohmytv.server.TvAgentConfig
import com.ohmytv.server.TvAgentController

import com.ohmytv.core.agent.AgentConfig
import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationRequest
import com.ohmytv.core.agent.AgentErrorCode
import com.ohmytv.core.agent.AgentLoop
import com.ohmytv.core.agent.AgentProgress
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.logging.Level
import java.util.logging.Logger

private val logger: Logger = Logger.getLogger(DeviceAgentTask::class.java.name)

private const val MAX_DETAIL_LENGTH: Int = 500

/**
 * 设备级 Agent 任务。
 *
 * 任务协程挂在控制器的服务级作用域上，连接只是把进度和确认请求发回手机的通道：
 * 手机锁屏断线不再取消任务，同一设备重连后继续收到后续进度。
 */
internal class DeviceAgentTask(
    private val controller: TvAgentController,
    private val config: TvAgentConfig,
    private val deviceId: String,
    private val clock: Clock,
    /** 按设备投递：设备离线时静默丢弃，任务结果不受影响。 */
    private val send: suspend (ServerMessage) -> Unit,
    /** 只投递给发起任务的连接；连接已不在时返回 false，确认请求随连接失效。 */
    private val sendToOrigin: suspend (ServerMessage) -> Boolean,
) {
    private var job: Job? = null
    private val cancelled = AtomicBoolean(false)
    private val cancelNoticeSent = AtomicBoolean(false)
    private val originDisconnected = AtomicBoolean(false)
    private val remoteConfirmationGate = DeferredConfirmationGate(
        send = sendToOrigin,
        timeoutMs = config.agentConfirmationTimeoutMillis,
    )

    /** 危险动作确认只发给发起任务的连接，电视本地确认并行等待，这条是安全不变量。 */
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

    private fun isActive(): Boolean = job?.isActive == true

    /** 启动一个 Agent 任务；任务槽已被其他设备占用时返回 DEVICE_BUSY。 */
    suspend fun start(text: String) {
        if (isActive()) {
            send(ServerMessage.Error("已有 Agent 任务正在进行，请稍后再试", "TASK_IN_PROGRESS"))
            return
        }
        val llm = controller.llmClient
        if (llm == null) {
            controller.updateTaskStatus("error", "LLM 未配置", deviceId)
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
            controller.updateTaskStatus("error", "设备控制通道未初始化", deviceId)
            send(
                ServerMessage.Error(
                    "设备控制通道未初始化，请重新启动电视端应用",
                    AgentErrorCode.DEVICE_UNAVAILABLE.name,
                ),
            )
            return
        }
        val slot = controller.acquireDeviceTask(deviceId, DeviceTaskKind.AGENT)
        if (slot == null) {
            send(ServerMessage.Error(controller.deviceBusyMessage(), "DEVICE_BUSY"))
            return
        }

        cancelled.set(false)
        cancelNoticeSent.set(false)
        val task = AgentTask(
            instruction = text,
            conversationId = deviceId,
            startedAt = clock.nowMillis(),
            limits = agentConfig(),
            conversationHistory = controller.agentHistory(deviceId),
        )
        val runningDetail = "Agent 正在执行：${redact(text)}"
        controller.updateTaskStatus("running", runningDetail, deviceId)
        send(ServerMessage.State(state = "running", detail = runningDetail))
        // 任务跑在服务级作用域里：连接断开只影响投递，不影响任务本身。
        val startedJob = controller.serviceScope.launch {
            runTask(task, llm, device)
        }
        job = startedJob
        slot.onCancel { cancel() }
        startedJob.invokeOnCompletion {
            controller.releaseDeviceTask(slot)
            if (job === startedJob) {
                job = null
            }
        }
    }

    /**
     * 发起任务的连接断开：待确认请求随连接失效，按拒绝收尾并写审计。
     *
     * 不能等超时：那条连接已经收不到 confirm，同一设备重连的新连接也批不了。
     * 任务本身仍挂在设备上继续跑，之后的确认请求因找不到发起连接而直接判拒绝。
     */
    fun onOriginDisconnected() {
        if (!originDisconnected.compareAndSet(false, true)) {
            return
        }
        if (remoteConfirmationGate.abortPending() == 0) {
            return
        }
        controller.updateTaskStatus("running", "发起设备已断开，待确认的危险操作已作废", deviceId)
        controller.auditLogger.log(
            AuditEvent(
                timestampMs = clock.nowMillis(),
                path = AuditPath.SLOW,
                type = AuditEventType.CONFIRM_RESULT,
                tool = "confirm",
                resultSummary = "发起设备已断开",
                success = false,
                detail = "待确认的危险操作随发起连接失效，按拒绝处理",
            ),
        )
    }

    /** 取消任务；任一已配对设备或电视本地都能触发，收尾由任务自己上报。 */
    fun cancel() {
        cancelled.set(true)
        // 协程取消只负责停手，状态要在这里写：任务被取消时不会走到结果分支。
        if (job?.isActive == true) {
            controller.updateTaskStatus("cancelled", "任务已取消", deviceId)
        }
        job?.cancel()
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

    private suspend fun runTask(
        task: AgentTask,
        llm: LlmClient,
        device: DeviceGateway,
    ) {
        val result = try {
            val loop = AgentLoop(
                device = device,
                llm = llm,
                clock = clock,
                searchProvider = controller::searchGatewayFor,
                playbackProvider = controller::playbackRunnerFor,
                targetPackageName = config.targetPackageName,
                deniedLaunchPackages = config.deniedLaunchPackages,
                installedApps = controller.installedApps,
                confirmationGate = confirmationGate,
                // 任务只由设备级取消停下，连接断开不再中断执行。
                isCancelled = { cancelled.get() },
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
                activePlugin = controller.defaultAppResolution().targetPlugin?.plugin,
                activePlugins = controller.installedAppPlugins().map { it.plugin },
                // 每次任务都按当前默认应用与显式应用名重新解析目标应用。
                defaultAppId = controller.defaultAppStore.load(),
                installedAppPlugins = controller.installedAppPlugins(),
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
            deviceId,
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

        when {
            result.errorCode == AgentErrorCode.CANCELLED -> {
                // 状态与推送用同一个脱敏值，避免两侧文案不一致。
                val summary = redact(result.summary)
                controller.updateTaskStatus("cancelled", summary, deviceId)
                if (cancelNoticeSent.compareAndSet(false, true)) {
                    runCatching {
                        send(ServerMessage.State(state = "cancelled", detail = summary))
                    }
                }
            }

            result.success -> {
                controller.updateTaskStatus("done", redact(result.summary), deviceId)
                send(ServerMessage.TaskDone(redact(result.summary)))
            }

            else -> {
                controller.updateTaskStatus("error", redact(result.error ?: result.summary), deviceId)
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
