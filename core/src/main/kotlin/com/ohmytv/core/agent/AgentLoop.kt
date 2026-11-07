package com.ohmytv.core.agent

import com.ohmytv.core.audit.AuditEvent
import com.ohmytv.core.audit.AuditEventType
import com.ohmytv.core.audit.AuditLogger
import com.ohmytv.core.audit.AuditPath
import com.ohmytv.core.audit.NoopAuditLogger
import com.ohmytv.core.cache.CachedStep
import com.ohmytv.core.cache.NoOpTaskCache
import com.ohmytv.core.cache.TaskCache
import com.ohmytv.core.cache.TaskCacheEnvironment
import com.ohmytv.core.cache.TaskCacheRecorder
import com.ohmytv.core.cache.TaskCacheReplayResult
import com.ohmytv.core.cache.TaskCacheReplayer
import com.ohmytv.core.cache.TaskIntent
import com.ohmytv.core.cache.TaskIntentExtractor
import com.ohmytv.core.cache.UiFingerprint
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.LlmErrorCode
import com.ohmytv.core.llm.LlmException
import com.ohmytv.core.playback.PlaybackRunner
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * LLM Agent 慢路径主循环。
 *
 * 流程：observe -> 检查取消/超时/步数/连续失败 -> 可选重规划 -> Executor 选工具
 * -> 安全检查（危险动作走确认门）-> 执行 -> 再 observe -> Reflector
 * -> 更新状态/笔记 -> 检查 finish/fail -> 下一轮。
 *
 * 所有等待都有上限；取消后不再执行任何新动作。
 */
class AgentLoop(
    private val device: DeviceGateway,
    private val llm: LlmClient,
    private val clock: Clock,
    private val search: SearchGateway? = null,
    private val playback: PlaybackRunner? = null,
    private val targetPackageName: String? = null,
    private val allowedLaunchPackages: Set<String> = emptySet(),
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
) {
    private var executionPath: AgentExecutionPath = AgentExecutionPath.SLOW_PATH
    private var taskStartLogged: Boolean = false

    /** 对外入口：记录任务开始/结束和错误，内部循环见 [execute]。 */
    suspend fun run(task: AgentTask): AgentResult {
        executionPath = AgentExecutionPath.SLOW_PATH
        taskStartLogged = false
        var result: AgentResult? = null
        try {
            val executed = execute(task)
            result = executed
            // 路径在缓存查找后才确定；这里补记早于缓存的开始事件。
            logTaskStart(task)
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
            logTaskStart(task)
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
        }
    }

    /** 按实际执行路径记录一次任务开始，避免快路径被误标为慢路径。 */
    private fun logTaskStart(task: AgentTask) {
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

    private fun currentAuditPath(): AuditPath = when (executionPath) {
        AgentExecutionPath.FAST_PATH_HIT -> AuditPath.FAST
        AgentExecutionPath.FAST_PATH_FALLBACK,
        AgentExecutionPath.SLOW_PATH,
        -> AuditPath.SLOW
    }

    private suspend fun execute(task: AgentTask): AgentResult {
        val limits = task.limits
        val steps = mutableListOf<AgentProgress>()
        if (task.instruction.isBlank()) {
            return failure(AgentErrorCode.INVALID_REQUEST, "任务指令不能为空", steps)
        }
        if (task.instruction.length > MAX_INSTRUCTION_LENGTH) {
            return failure(AgentErrorCode.INVALID_REQUEST, "任务指令过长", steps)
        }
        val status = runCatching { device.status() }.getOrNull()
        if (status == null || !status.available) {
            return failure(
                AgentErrorCode.DEVICE_UNAVAILABLE,
                status?.message ?: "没有可用的电视控制通道",
                steps,
            )
        }
        if (!status.capabilities.observe) {
            return failure(AgentErrorCode.DEVICE_UNAVAILABLE, "当前控制通道不支持读取界面", steps)
        }

        val startedAt = if (task.startedAt > 0) task.startedAt else clock.nowMillis()
        val deadline = startedAt + limits.totalTimeoutMs
        val memory = AgentMemory(limits)
        val planner = AgentPlanner(llm, limits, limits.plannerEnabled)
        val executor = AgentExecutor(llm, limits)
        val reflector = AgentReflector(llm, limits, limits.llmReflectionEnabled)
        val notetaker = AgentNotetaker(llm, limits, limits.notetakerEnabled)
        val tools = AgentTools(
            device = device,
            search = search,
            playback = playback,
            config = limits,
            targetPackageName = targetPackageName,
            allowedLaunchPackages = allowedLaunchPackages,
            isActive = { !isCancelled() },
            vision = visionClient,
            questionGate = questionGate,
        )

        var observation = safeObserve()
            ?: return failure(AgentErrorCode.DEVICE_UNAVAILABLE, "无法读取电视界面", steps)
        var mediaState = safeMediaState()
        var state = memory.recordObservation(AgentState(), observation, mediaState)
        var pendingRecovery: AgentToolCall? = null
        val popupCloser = PopupCloser(device)
        var popupCloseCount = 0

        executionPath = AgentExecutionPath.SLOW_PATH
        val cacheEnabled = taskCache !== NoOpTaskCache
        val taskIntent: TaskIntent? = if (cacheEnabled) {
            TaskIntentExtractor.extract(task.instruction)
        } else {
            null
        }
        val environment: TaskCacheEnvironment? = if (cacheEnabled) {
            UiFingerprint.environment(
                observation = observation,
                screenSize = status.screenSize,
                targetPackageName = targetPackageName ?: observation.packageName,
                targetAppVersion = targetAppVersion,
            )
        } else {
            null
        }
        val trajectory = mutableListOf<CachedStep>()
        var cacheable = cacheEnabled
        var dangerousEncountered = false

        if (cacheEnabled && environment != null) {
            if (cancellationRequested()) {
                return cancelled(steps)
            }
            val match = taskCache.lookup(task.instruction, environment)
            if (match != null) {
                val replayer = TaskCacheReplayer(
                    device = device,
                    execute = { call, current -> tools.execute(call, current) },
                    auditLogger = auditLogger,
                    clock = { clock.nowMillis() },
                )
                when (
                    val replay = replayer.replay(
                        entry = match.entry,
                        variables = match.variables,
                        initialObservation = observation,
                        isActive = { !isCancelled() },
                        remainingMs = { deadline - clock.nowMillis() },
                    )
                ) {
                    is TaskCacheReplayResult.Success -> {
                        executionPath = AgentExecutionPath.FAST_PATH_HIT
                        logTaskStart(task)
                        replay.steps.forEach { emit(steps, it) }
                        return AgentResult(
                            success = true,
                            summary = redact(replay.result.summary) ?: "任务完成",
                            steps = steps.toList(),
                            title = redact(replay.result.title),
                            source = redact(replay.result.source),
                            episode = replay.result.episode,
                            playbackState = replay.result.playbackState,
                            path = AgentExecutionPath.FAST_PATH_HIT,
                        )
                    }

                    is TaskCacheReplayResult.Fallback -> {
                        if (!isCancelled()) {
                            taskCache.markFailure(match.entry)
                        }
                        executionPath = AgentExecutionPath.FAST_PATH_FALLBACK
                        logTaskStart(task)
                        emit(
                            steps,
                            AgentProgress(
                                step = 0,
                                toolName = "cache",
                                summary = redact("快路径回放失败，已回退慢路径：${replay.reason}"),
                                outcome = AgentOutcome.C,
                                path = AgentExecutionPath.FAST_PATH_FALLBACK,
                            ),
                        )
                        // 回放可能已经执行了部分动作，慢路径必须从当前真实界面继续，
                        // 不能继续使用回放前的旧观测。
                        val recovered = safeObserve()
                        if (recovered == null || recovered.error != null) {
                            return failure(
                                AgentErrorCode.DEVICE_UNAVAILABLE,
                                "快路径回退后无法读取电视界面",
                                steps,
                            )
                        }
                        observation = recovered
                        mediaState = safeMediaState()
                        state = memory.recordObservation(state, observation, mediaState)
                    }
                }
            }
        }

        logTaskStart(task)

        while (true) {
            if (cancellationRequested()) {
                return cancelled(steps)
            }
            if (clock.nowMillis() >= deadline) {
                return failure(AgentErrorCode.TOTAL_TIMEOUT, "任务执行超时", steps)
            }
            if (state.step >= limits.maxSteps) {
                return failure(AgentErrorCode.STEP_LIMIT, "任务已达到最大步数", steps)
            }
            if (state.consecutiveNoChange >= limits.maxConsecutiveNoChange) {
                return failure(AgentErrorCode.NO_PROGRESS, "连续多次界面没有变化，任务已停止", steps)
            }
            if (state.consecutiveFailure >= limits.maxConsecutiveFailure) {
                return failure(AgentErrorCode.REPEATED_FAILURE, "连续多次动作失败，任务已停止", steps)
            }

            // 广告、更新、评分弹窗只按白名单关闭，不需要危险操作确认。
            if (popupCloseCount < MAX_POPUP_CLOSES) {
                val popupResult = popupCloser.closeIfPresent(observation)
                if (popupResult.closed) {
                    popupCloseCount += 1
                    val afterPopup = popupResult.observation ?: safeObserve() ?: observation
                    state = memory.recordStep(
                        state = state,
                        record = AgentActionRecord(
                            step = state.step + 1,
                            toolName = "popup_close",
                            argumentsSummary = popupResult.match?.signature.orEmpty(),
                            resultSummary = popupResult.summary,
                            success = true,
                        ),
                        outcome = AgentOutcome.A,
                        errorDescription = null,
                        summary = popupResult.summary,
                        notes = state.importantNotes,
                        noChange = false,
                    )
                    observation = afterPopup
                    mediaState = safeMediaState()
                    auditLogger.log(
                        AuditEvent(
                            timestampMs = clock.nowMillis(),
                            path = currentAuditPath(),
                            type = AuditEventType.POPUP_CLOSED,
                            step = state.step,
                            tool = "popup_close",
                            resultSummary = popupResult.summary,
                            success = true,
                            detail = popupResult.match?.kind?.name,
                        ),
                    )
                    emit(
                        steps,
                        AgentProgress(
                            step = state.step,
                            toolName = "popup_close",
                            summary = redact(popupResult.summary),
                            outcome = AgentOutcome.A,
                            mediaState = mediaState,
                        ),
                    )
                    continue
                }
            }

            if (limits.plannerEnabled && (state.plan.isEmpty() || state.needsReplan)) {
                val plan = try {
                    planner.plan(task, state, forceReplan = state.needsReplan)
                } catch (error: LlmException) {
                    return llmFailure(error, steps)
                } catch (error: TimeoutCancellationException) {
                    return failure(AgentErrorCode.LLM_TIMEOUT, "LLM 规划超时", steps)
                } catch (error: CancellationException) {
                    throw error
                }
                state = state.copy(
                    plan = plan.plan,
                    completedPlan = plan.completed,
                    planThought = plan.thought,
                    needsReplan = false,
                )
            }

            val decision = if (pendingRecovery != null) {
                val recovery = pendingRecovery
                pendingRecovery = null
                AgentDecision.ToolCall(recovery)
            } else {
                try {
                    executor.decide(task, state, observation, mediaState)
                } catch (error: LlmException) {
                    return llmFailure(error, steps)
                } catch (error: TimeoutCancellationException) {
                    return failure(AgentErrorCode.LLM_TIMEOUT, "LLM 决策超时", steps)
                } catch (error: CancellationException) {
                    throw error
                }
            }

            val call = when (decision) {
                is AgentDecision.ToolCall -> decision.call
                is AgentDecision.Invalid -> {
                    state = memory.recordStep(
                        state = state,
                        record = AgentActionRecord(
                            step = state.step + 1,
                            toolName = "invalid",
                            argumentsSummary = "",
                            resultSummary = decision.reason,
                            success = false,
                        ),
                        outcome = AgentOutcome.C,
                        errorDescription = decision.reason,
                        summary = decision.reason,
                        notes = state.importantNotes,
                        noChange = false,
                    )
                    auditLogger.log(
                        AuditEvent(
                            timestampMs = clock.nowMillis(),
                            path = currentAuditPath(),
                            type = AuditEventType.ERROR,
                            step = state.step,
                            tool = "invalid",
                            resultSummary = decision.reason,
                            success = false,
                        ),
                    )
                    emit(
                        steps,
                        AgentProgress(
                            step = state.step,
                            thought = decision.thought,
                            toolName = "invalid",
                            summary = redact(decision.reason),
                            outcome = AgentOutcome.C,
                        ),
                    )
                    continue
                }
            }

            if (cancellationRequested()) {
                return cancelled(steps)
            }

            val danger = DangerousActionClassifier.classify(call, observation)
            if (danger != null) {
                // 包含危险动作的轨迹永不写入缓存，即使本次获得确认。
                dangerousEncountered = true
                cacheable = false
                val confirmationDecision = confirmDangerousAction(danger, state)
                if (confirmationDecision != AgentConfirmationDecision.APPROVED) {
                    val denial = if (confirmationDecision == AgentConfirmationDecision.TIMEOUT) {
                        "危险操作确认超时，已拒绝：${danger.reason}"
                    } else {
                        "危险操作未获确认：${danger.reason}"
                    }
                    state = memory.recordStep(
                        state = state,
                        record = AgentActionRecord(
                            step = state.step + 1,
                            toolName = call.name,
                            argumentsSummary = tools.argumentsSummary(call),
                            resultSummary = denial,
                            success = false,
                        ),
                        outcome = AgentOutcome.C,
                        errorDescription = denial,
                        summary = denial,
                        notes = state.importantNotes,
                        noChange = false,
                        deniedActionSignatures = state.deniedActionSignatures + danger.signature,
                    )
                    auditLogger.log(
                        AuditEvent(
                            timestampMs = clock.nowMillis(),
                            path = currentAuditPath(),
                            type = AuditEventType.ACTION,
                            step = state.step,
                            tool = call.name,
                            argumentsSummary = tools.argumentsSummary(call),
                            resultSummary = denial,
                            success = false,
                            detail = confirmationDecision.name,
                        ),
                    )
                    emit(
                        steps,
                        AgentProgress(
                            step = state.step,
                            thought = call.thought,
                            toolName = call.name,
                            summary = redact(denial),
                            outcome = AgentOutcome.C,
                            mediaState = mediaState,
                        ),
                    )
                    continue
                }
            }

            if (cancellationRequested()) {
                return cancelled(steps)
            }

            if (cacheable &&
                !TaskCacheRecorder.isIgnored(call.name) &&
                !TaskCacheRecorder.isTerminal(call.name)
            ) {
                val cachedStep = TaskCacheRecorder.buildStep(
                    call = call,
                    observation = observation,
                    mediaState = mediaState,
                    screenSize = status.screenSize,
                    variables = taskIntent?.variables.orEmpty(),
                )
                if (cachedStep == null) {
                    // 含敏感参数或无法安全定位的步骤不能进入缓存。
                    cacheable = false
                } else {
                    trajectory += cachedStep
                }
            }

            val result = withTimeoutOrNull(
                (deadline - clock.nowMillis()).coerceAtLeast(1L),
            ) {
                tools.execute(call, observation)
            } ?: return failure(AgentErrorCode.TOTAL_TIMEOUT, "任务执行超时", steps)
            auditLogger.log(
                AuditEvent(
                    timestampMs = clock.nowMillis(),
                    path = currentAuditPath(),
                    type = AuditEventType.ACTION,
                    step = state.step + 1,
                    tool = call.name,
                    argumentsSummary = tools.argumentsSummary(call),
                    resultSummary = result.summary,
                    success = result.success,
                ),
            )
            val terminal = result.terminal
            if (terminal != null) {
                return when (terminal) {
                    is AgentTerminal.Finish -> {
                        val outcome = if (terminal.success) AgentOutcome.A else AgentOutcome.C
                        emit(
                            steps,
                            AgentProgress(
                                step = state.step + 1,
                                thought = call.thought,
                                toolName = call.name,
                                summary = terminal.summary,
                                outcome = outcome,
                                mediaState = terminal.mediaState,
                            ),
                        )
                        if (terminal.success) {
                            saveSuccessfulTrajectory(
                                taskIntent = taskIntent,
                                environment = environment,
                                trajectory = trajectory,
                                cacheable = cacheable,
                                dangerousEncountered = dangerousEncountered,
                                terminal = terminal,
                                observation = observation,
                                mediaState = terminal.mediaState ?: mediaState,
                            )
                        }
                        AgentResult(
                            success = terminal.success,
                            summary = terminal.summary,
                            errorCode = if (terminal.success) null else AgentErrorCode.TOOL_FAILED,
                            error = if (terminal.success) null else terminal.summary,
                            steps = steps.toList(),
                            title = terminal.title,
                            source = terminal.source,
                            episode = terminal.episode,
                            playbackState = terminal.mediaState?.playbackState?.name?.lowercase(),
                            path = executionPath,
                        )
                    }

                    is AgentTerminal.Fail -> {
                        emit(
                            steps,
                            AgentProgress(
                                step = state.step + 1,
                                thought = call.thought,
                                toolName = call.name,
                                summary = terminal.reason,
                                outcome = AgentOutcome.C,
                                mediaState = result.mediaState,
                            ),
                        )
                        failure(terminal.errorCode, terminal.reason, steps)
                    }
                }
            }

            val after = result.observation
                ?: safeObserve()
                ?: observation.copy(error = "动作后读取界面失败")
            val afterMedia = result.mediaState ?: safeMediaState()
            val reflection = reflector.reflect(
                task = task,
                before = observation,
                after = after,
                toolResult = result,
                beforeMediaState = mediaState,
                afterMediaState = afterMedia,
            )
            if (!result.success || reflection.outcome != AgentOutcome.A) {
                // 只缓存每一步都成功且符合预期的干净轨迹。
                cacheable = false
            }
            val notes = if (reflection.outcome == AgentOutcome.A && limits.notetakerEnabled) {
                notetaker.take(task, state, after, result)
            } else {
                state.importantNotes
            }
            state = memory.recordStep(
                state = state,
                record = AgentActionRecord(
                    step = state.step + 1,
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
            state = memory.recordObservation(state, after, afterMedia)
            observation = after
            mediaState = afterMedia
            if (reflection.outcome == AgentOutcome.B && !isBackAction(call)) {
                pendingRecovery = BACK_RECOVERY
            }
            emit(
                steps,
                AgentProgress(
                    step = state.step,
                    thought = call.thought,
                    toolName = call.name,
                    summary = result.summary,
                    outcome = reflection.outcome,
                    mediaState = afterMedia,
                ),
            )
        }
    }

    /** 危险动作确认；同一签名被拒绝后不再询问。 */
    private suspend fun confirmDangerousAction(
        danger: DangerousAction,
        state: AgentState,
    ): AgentConfirmationDecision {
        if (danger.signature in state.deniedActionSignatures) {
            return AgentConfirmationDecision.DENIED
        }
        val request = AgentConfirmationRequest(
            id = UUID.randomUUID().toString(),
            action = SensitiveTextRedactor.redact(danger.action) ?: danger.action,
            reason = SensitiveTextRedactor.redact(danger.reason) ?: danger.reason,
        )
        auditLogger.log(
            AuditEvent(
                timestampMs = clock.nowMillis(),
                path = currentAuditPath(),
                type = AuditEventType.CONFIRM_REQUEST,
                tool = danger.category.name,
                resultSummary = request.reason,
                confirmationId = request.id,
            ),
        )
        val decision = try {
            confirmationGate.requestDecision(request)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            AgentConfirmationDecision.DENIED
        }
        auditLogger.log(
            AuditEvent(
                timestampMs = clock.nowMillis(),
                path = currentAuditPath(),
                type = AuditEventType.CONFIRM_RESULT,
                tool = danger.category.name,
                resultSummary = request.action,
                success = decision == AgentConfirmationDecision.APPROVED,
                confirmationId = request.id,
                detail = decision.name,
            ),
        )
        return decision
    }

    private fun isBackAction(call: AgentToolCall): Boolean {
        if (call.name != "press_key") {
            return false
        }
        val key = (call.arguments["key"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.content
        return key.equals("BACK", ignoreCase = true)
    }

    private suspend fun cancellationRequested(): Boolean {
        if (isCancelled()) {
            return true
        }
        currentCoroutineContext().ensureActive()
        return false
    }

    private suspend fun safeObserve(): Observation? = try {
        device.observe()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private suspend fun safeMediaState(): MediaState? = try {
        device.mediaState()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private suspend fun emit(steps: MutableList<AgentProgress>, progress: AgentProgress) {
        val withPath = progress.copy(
            path = progress.path ?: executionPath,
        )
        steps += withPath
        onProgress(withPath)
    }

    /**
     * 慢路径成功后保存轨迹；危险动作、失败步骤、含敏感参数的步骤
     * 以及超过 [TaskCacheRecorder.MAX_STEPS] 的轨迹都不会写入缓存。
     */
    private fun saveSuccessfulTrajectory(
        taskIntent: TaskIntent?,
        environment: TaskCacheEnvironment?,
        trajectory: List<CachedStep>,
        cacheable: Boolean,
        dangerousEncountered: Boolean,
        terminal: AgentTerminal.Finish,
        observation: Observation,
        mediaState: MediaState?,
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
            trajectory.any { it.toolName == "play" || it.toolName == "switch_source" }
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
            now = clock.nowMillis(),
        ) ?: return
        // 缓存是优化项，写入失败不能影响已经成功的任务结果。
        runCatching { taskCache.record(entry) }
    }

    private fun llmFailure(error: LlmException, steps: List<AgentProgress>): AgentResult {
        val (code, message) = when (error.errorCode) {
            LlmErrorCode.UNAUTHORIZED -> AgentErrorCode.LLM_UNAUTHORIZED to
                "LLM 认证失败，请检查 API Key"
            LlmErrorCode.TIMEOUT -> AgentErrorCode.LLM_TIMEOUT to "LLM 请求超时"
            LlmErrorCode.TOOL_CALL_UNSUPPORTED -> AgentErrorCode.LLM_TOOL_CALL_UNSUPPORTED to
                "模型不支持工具调用，且 JSON 回退失败"
            LlmErrorCode.BAD_RESPONSE -> AgentErrorCode.LLM_BAD_RESPONSE to
                "LLM 返回了无法解析的响应"
        }
        return failure(code, message, steps)
    }

    private fun failure(
        code: AgentErrorCode,
        message: String,
        steps: List<AgentProgress>,
    ): AgentResult = AgentResult(
        success = false,
        summary = redact(message) ?: message,
        errorCode = code,
        error = redact(message) ?: message,
        steps = steps.toList(),
        path = executionPath,
    )

    private fun cancelled(steps: List<AgentProgress>): AgentResult = AgentResult(
        success = false,
        summary = "任务已取消",
        errorCode = AgentErrorCode.CANCELLED,
        error = "任务已取消",
        steps = steps.toList(),
        path = executionPath,
    )

    private fun redact(text: String?): String? = SensitiveTextRedactor.redact(text)

    private companion object {
        const val MAX_INSTRUCTION_LENGTH: Int = 1_000
        const val MAX_POPUP_CLOSES: Int = 3
        val BACK_RECOVERY = AgentToolCall(
            name = "press_key",
            arguments = kotlinx.serialization.json.buildJsonObject {
                put("key", "BACK")
                put("count", 1)
            },
        )
    }
}
