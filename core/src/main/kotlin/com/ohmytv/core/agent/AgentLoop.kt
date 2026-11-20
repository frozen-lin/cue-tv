package com.ohmytv.core.agent

import com.ohmytv.core.audit.AuditEvent
import com.ohmytv.core.audit.AuditEventType
import com.ohmytv.core.audit.AuditLogger
import com.ohmytv.core.audit.AuditPath
import com.ohmytv.core.audit.NoopAuditLogger
import com.ohmytv.core.apps.ActiveAppPlugin
import com.ohmytv.core.apps.TargetAppResolver
import com.ohmytv.core.apps.TvAppPlugin
import com.ohmytv.core.cache.NoOpTaskCache
import com.ohmytv.core.cache.TaskCache
import com.ohmytv.core.cache.TaskIntentExtractor
import com.ohmytv.core.cache.UiFingerprint
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.EmptyInstalledAppsProvider
import com.ohmytv.core.device.InstalledAppsProvider
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.LlmException
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.core.playback.PlaybackRunner
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * LLM Agent 慢路径主循环。
 *
 * 流程：observe -> 检查取消/超时/步数/连续失败 -> 可选重规划 -> Executor 选工具
 * -> 安全检查（危险动作走确认门）-> 执行 -> 再 observe -> Reflector
 * -> 更新状态/笔记 -> 检查 finish/fail -> 下一轮。
 *
 * 所有等待都有上限；取消后不再执行任何新动作。执行状态集中在
 * [AgentExecutionContext]，各段逻辑拆到独立 handler，便于单测与维护。
 */
class AgentLoop(
    private val device: DeviceGateway,
    private val llm: LlmClient,
    private val clock: Clock,
    private val search: SearchGateway? = null,
    private val playback: PlaybackRunner? = null,
    /** 按本次解析出的目标插件取搜索网关；默认沿用装配期固定依赖。 */
    private val searchProvider: (String?) -> SearchGateway? = { search },
    /** 按本次解析出的目标插件取起播入口；默认沿用装配期固定依赖。 */
    private val playbackProvider: (String?) -> PlaybackRunner? = { playback },
    private val targetPackageName: String? = null,
    private val deniedLaunchPackages: Set<String> = emptySet(),
    /** 已安装可启动应用清单；平台层未注入时 launch_app 只能按包名启动。 */
    private val installedApps: InstalledAppsProvider = EmptyInstalledAppsProvider,
    private val confirmationGate: AgentConfirmationGate = DenyAllConfirmationGate,
    private val isCancelled: () -> Boolean = { false },
    private val onProgress: suspend (AgentProgress) -> Unit = {},
    /** 成功路径缓存；默认空实现，保持既有测试和调用方行为不变。 */
    private val taskCache: TaskCache = NoOpTaskCache,
    /** 目标应用版本；由 app 运行时从 PackageManager 注入。 */
    private val targetAppVersion: String? = null,
    private val auditLogger: AuditLogger = NoopAuditLogger,
    /** 可选视觉模型；未配置时不影响 Agent 主流程。 */
    private val visionClient: com.ohmytv.core.vision.VisionClient? = null,
    /** 可选提问门；服务端注入后 ask_user 会暂停等待回答。 */
    private val questionGate: AgentQuestionGate = UnavailableQuestionGate,
    /** 主插件（提供检索/起播的应用）；为 null 时只有通用工具可用。 */
    private val activePlugin: TvAppPlugin? = null,
    /** 已安装并可用的全部插件；为空时退化为只有主插件。 */
    private val activePlugins: List<TvAppPlugin> = emptyList(),
    /** 默认应用标识；由设备级偏好注入，不随单部手机变化。 */
    private val defaultAppId: String? = null,
    /** 当前已安装插件；为空时保留装配期注入的目标应用，兼容无插件宿主。 */
    private val installedAppPlugins: List<ActiveAppPlugin> = emptyList(),
    private val targetAppResolver: TargetAppResolver = TargetAppResolver(),
) {
    /** 当前任务的执行上下文；run 结束后清空，避免跨任务串状态。 */
    private var executionContext: AgentExecutionContext? = null

    /** 对外入口：记录任务开始/结束和错误，内部循环见 [execute]。 */
    suspend fun run(task: AgentTask): AgentResult {
        var result: AgentResult? = null
        var startLogged = false
        try {
            val executed = execute(task)
            result = executed
            startLogged = logTaskStart(task)
            if (!executed.success && executed.errorCode != null) {
                auditLogger.log(
                    AuditEvent(
                        timestampMs = clock.nowMillis(),
                        path = currentAuditPath(),
                        type = AuditEventType.ERROR,
                        resultSummary = executed.error ?: executed.summary,
                        success = false,
                        detail = executed.errorCode.name,
                    ),
                )
            }
            return executed
        } finally {
            if (!startLogged) {
                logTaskStart(task)
            }
            auditLogger.log(
                AuditEvent(
                    timestampMs = clock.nowMillis(),
                    path = currentAuditPath(),
                    type = AuditEventType.TASK_END,
                    resultSummary = result?.summary ?: "任务异常结束",
                    success = result?.success ?: false,
                    detail = result?.errorCode?.name,
                ),
            )
            executionContext = null
        }
    }

    private fun currentAuditPath(): AuditPath =
        executionContext?.currentAuditPath() ?: AuditPath.SLOW

    /** 记录任务开始；幂等，返回是否已调用过。 */
    private fun logTaskStart(task: AgentTask): Boolean {
        val context = executionContext
        if (context == null) {
            auditLogger.log(
                AuditEvent(
                    timestampMs = clock.nowMillis(),
                    path = AuditPath.SLOW,
                    type = AuditEventType.TASK_START,
                    detail = task.instruction,
                ),
            )
        } else {
            context.logTaskStart()
        }
        return true
    }

    private suspend fun execute(task: AgentTask): AgentResult {
        val limits = task.limits
        if (task.instruction.isBlank()) {
            return failure(AgentErrorCode.INVALID_REQUEST, "任务指令不能为空", emptyList())
        }
        if (task.instruction.length > MAX_INSTRUCTION_LENGTH) {
            return failure(AgentErrorCode.INVALID_REQUEST, "任务指令过长", emptyList())
        }
        val status = runCatching { device.status() }.getOrNull()
        if (status == null || !status.available) {
            return failure(
                AgentErrorCode.DEVICE_UNAVAILABLE,
                status?.message ?: "没有可用的电视控制通道",
                emptyList(),
            )
        }
        if (!status.capabilities.observe) {
            return failure(AgentErrorCode.DEVICE_UNAVAILABLE, "当前控制通道不支持读取界面", emptyList())
        }

        val startedAt = if (task.startedAt > 0) task.startedAt else clock.nowMillis()
        val deadline = startedAt + limits.totalTimeoutMs
        val memory = AgentMemory(limits)
        val planner = AgentPlanner(llm, limits, limits.plannerEnabled)
        val targetApp = targetAppResolver.resolve(task.instruction, installedAppPlugins, defaultAppId)
        val effectiveTargetPackage = targetApp.targetPackageName ?: targetPackageName
        val effectivePlugin = targetApp.targetPlugin?.plugin ?: activePlugin
        val effectivePlugins = if (installedAppPlugins.isNotEmpty() && activePlugins.isEmpty()) {
            listOfNotNull(effectivePlugin)
        } else {
            activePlugins
        }
        val effectiveVersion = targetApp.targetPlugin?.versionName ?: targetAppVersion
        val targetPluginId = targetApp.targetPlugin?.plugin?.id
        val effectiveSearch = searchProvider(targetPluginId)
        val effectivePlayback = playbackProvider(targetPluginId)
        val executor = AgentExecutor(
            llm,
            limits,
            effectiveTargetPackage,
            effectivePlugin?.displayName,
            installedApps,
            effectivePlugins,
        )
        val reflector = AgentReflector(llm, limits, limits.llmReflectionEnabled)
        val notetaker = AgentNotetaker(llm, limits, limits.notetakerEnabled)
        // 最近一次起播结果由本循环持有，工具结果回传后更新，finish 通过 context lambda 读取。
        var lastPlayback: PlaybackResult? = null
        val tools = AgentTools(
            device = device,
            search = effectiveSearch,
            playback = effectivePlayback,
            config = limits,
            deniedLaunchPackages = deniedLaunchPackages,
            installedApps = installedApps,
            isActive = { !isCancelled() },
            vision = visionClient,
            questionGate = questionGate,
            activePlugin = effectivePlugin,
            activePlugins = effectivePlugins,
            lastPlayback = { lastPlayback },
        )
        val popupCloser = PopupCloser(device)
        val cacheEnabled = taskCache !== NoOpTaskCache

        val context = AgentExecutionContext(
            task = task,
            limits = limits,
            memory = memory,
            device = device,
            clock = clock,
            deadline = deadline,
            status = status,
            taskCache = taskCache,
            cacheEnabled = cacheEnabled,
            taskIntent = if (cacheEnabled) {
                TaskIntentExtractor.extract(task.instruction)
            } else {
                null
            },
            auditLogger = auditLogger,
            isCancelled = isCancelled,
            onProgress = onProgress,
        )
        executionContext = context
        context.cacheable = cacheEnabled

        // 第一步不强制观测：桌面等窗口可能读不到 UI 树，先让 LLM 用任务、
        // 目标应用和工具做决策。缓存指纹依赖观测，只有读取成功时才尝试快路径。
        if (cacheEnabled) {
            val initial = context.safeObserve()
            if (initial != null && initial.error == null) {
                context.observation = initial
                context.mediaState = context.safeMediaState()
                context.state = memory.recordObservation(context.state, initial, context.mediaState)
                context.environment = UiFingerprint.environment(
                    observation = initial,
                    screenSize = status.screenSize,
                    targetPackageName = effectiveTargetPackage ?: initial.packageName,
                    targetAppVersion = effectiveVersion,
                    pluginId = effectivePlugin?.id,
                )
            }
        }

        AgentFastPath(context, tools).attempt()?.let { return it }

        context.logTaskStart()

        val guard = LoopGuard(context)
        val popupCloseStep = PopupCloseStep(context, popupCloser)
        val dangerGate = DangerGate(context, tools, confirmationGate, tools.dangerousSemantics)
        val trajectoryRecorder = TrajectoryRecorder(context, tools.playbackToolNames)
        val terminalBuilder = TerminalBuilder(context, tools.playbackToolNames)
        val stepPostProcessor = StepPostProcessor(context, reflector, notetaker, tools)

        while (true) {
            guard.check()?.let { return it }

            // 广告、更新、评分弹窗只按白名单关闭，不需要危险操作确认。
            if (popupCloseStep.closeIfPending()) {
                continue
            }

            if (limits.plannerEnabled && (context.state.plan.isEmpty() || context.state.needsReplan)) {
                val plan = try {
                    planner.plan(task, context.state, forceReplan = context.state.needsReplan)
                } catch (error: LlmException) {
                    return context.llmFailure(error)
                } catch (error: TimeoutCancellationException) {
                    return context.failure(AgentErrorCode.LLM_TIMEOUT, "LLM 规划超时")
                } catch (error: CancellationException) {
                    throw error
                }
                context.state = context.state.copy(
                    plan = plan.plan,
                    completedPlan = plan.completed,
                    planThought = plan.thought,
                    needsReplan = false,
                )
            }

            val pendingRecovery = context.pendingRecovery
            val decision = if (pendingRecovery != null) {
                context.pendingRecovery = null
                AgentDecision.ToolCall(pendingRecovery)
            } else {
                try {
                    executor.decide(
                        task,
                        context.state,
                        context.observation,
                        context.mediaState,
                        tools.specs(context.observation),
                    )
                } catch (error: LlmException) {
                    return context.llmFailure(error)
                } catch (error: TimeoutCancellationException) {
                    return context.failure(AgentErrorCode.LLM_TIMEOUT, "LLM 决策超时")
                } catch (error: CancellationException) {
                    throw error
                }
            }

            val call = when (decision) {
                is AgentDecision.ToolCall -> decision.call
                is AgentDecision.Invalid -> {
                    context.state = memory.recordStep(
                        state = context.state,
                        record = AgentActionRecord(
                            step = context.state.step + 1,
                            toolName = "invalid",
                            argumentsSummary = "",
                            resultSummary = decision.reason,
                            success = false,
                        ),
                        outcome = AgentOutcome.C,
                        errorDescription = decision.reason,
                        summary = decision.reason,
                        notes = context.state.importantNotes,
                        noChange = false,
                    )
                    context.auditLogger.log(
                        AuditEvent(
                            timestampMs = clock.nowMillis(),
                            path = context.currentAuditPath(),
                            type = AuditEventType.ERROR,
                            step = context.state.step,
                            tool = "invalid",
                            resultSummary = decision.reason,
                            success = false,
                        ),
                    )
                    context.emit(
                        AgentProgress(
                            step = context.state.step,
                            thought = decision.thought,
                            toolName = "invalid",
                            summary = context.redact(decision.reason),
                            outcome = AgentOutcome.C,
                        ),
                    )
                    continue
                }
            }

            if (context.cancellationRequested()) {
                return context.cancelled()
            }

            // tap 的 nodeId 和 set_text 必须基于当前界面；没有观测时先补一次再重新决策。
            if (context.observation == null && needsObservation(call)) {
                val observed = context.safeObserve()
                    ?: return context.failure(AgentErrorCode.DEVICE_UNAVAILABLE, "无法读取电视界面")
                context.observation = observed
                context.mediaState = context.safeMediaState()
                context.state = memory.recordObservation(context.state, observed, context.mediaState)
                continue
            }

            if (dangerGate.confirmIfDangerous(call)) {
                continue
            }
            trajectoryRecorder.record(call)

            val result = withTimeoutOrNull(
                (deadline - clock.nowMillis()).coerceAtLeast(1L),
            ) {
                tools.execute(call, context.observation ?: Observation())
            } ?: return context.failure(AgentErrorCode.TOTAL_TIMEOUT, "任务执行超时")
            result.playback?.let { lastPlayback = it }
            context.auditLogger.log(
                AuditEvent(
                    timestampMs = clock.nowMillis(),
                    path = context.currentAuditPath(),
                    type = AuditEventType.ACTION,
                    step = context.state.step + 1,
                    tool = call.name,
                    argumentsSummary = tools.argumentsSummary(call),
                    resultSummary = result.summary,
                    success = result.success,
                ),
            )

            terminalBuilder.build(call, result)?.let { return it }
            stepPostProcessor.process(call, result)
        }
    }

    /** tap 的 nodeId 和 set_text 需要基于当前观测；坐标点击和滑动不需要。 */
    private fun needsObservation(call: AgentToolCall): Boolean = when (call.name) {
        "set_text" -> true
        "tap" -> (call.arguments["nodeId"] as? JsonPrimitive)
            ?.contentOrNull
            ?.isNotBlank() == true
        else -> false
    }

    private fun failure(
        code: AgentErrorCode,
        message: String,
        steps: List<AgentProgress>,
    ): AgentResult = agentFailure(code, message, steps, AgentExecutionPath.SLOW_PATH)

    private companion object {
        const val MAX_INSTRUCTION_LENGTH: Int = 1_000
    }
}
