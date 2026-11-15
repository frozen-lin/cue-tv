package com.ohmytv.server.ws
import com.ohmytv.server.DeviceCloseReason
import com.ohmytv.server.DeviceTaskKind
import com.ohmytv.server.commands.toDto
import com.ohmytv.server.TvAgentConfig
import com.ohmytv.server.TvAgentController
import com.ohmytv.server.commands.AgentCommandHandler
import com.ohmytv.server.commands.DeferredConfirmationGate
import com.ohmytv.server.commands.DeviceCommandHandler
import com.ohmytv.server.commands.PlaybackCommandHandler
import com.ohmytv.server.commands.SearchCommandHandler
import com.ohmytv.server.support.ConnectionCommandLimiter

import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationRequest
import com.ohmytv.core.agent.AgentToolCall
import com.ohmytv.core.agent.CompositeConfirmationGate
import com.ohmytv.core.agent.DangerousActionClassifier
import com.ohmytv.core.audit.AuditEvent
import com.ohmytv.core.audit.AuditEventType
import com.ohmytv.core.audit.AuditPath
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.DeviceActionNames
import com.ohmytv.protocol.ProtocolJson
import com.ohmytv.protocol.ServerMessage
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

private const val MAX_TEXT_LENGTH: Int = 1_000
private const val MAX_DEVICE_COMMANDS_PER_SECOND: Int = 10

/** 心跳无应答时使用的关闭码：可重连，不影响已配对凭据。 */
private const val HEARTBEAT_CLOSE_CODE: Short = 1001

/** 会话失效或认证失败使用的私有关闭码。 */
internal const val UNAUTHORIZED_CLOSE_CODE: Short = 4401

/**
 * 单个 WebSocket 连接的完整生命周期。
 *
 * 认证、保活、消息循环和清理彼此独立，避免单个函数过长。
 */
internal class WebSocketConnectionHandler(
    private val session: WebSocketSession,
    private val clientIp: String,
    private val cookieToken: String?,
    private val controller: TvAgentController,
    private val config: TvAgentConfig,
) {
    private val connectionId = UUID.randomUUID().toString()
    private val deviceCommands = DeviceCommandHandler(controller.deviceGateway, config)
    private val searchCommands = SearchCommandHandler(
        gateway = controller.searchGateway,
        targetAppName = controller.activeAppPlugin?.displayName,
    ) { keyword, outcome ->
        controller.rememberSearch(keyword, outcome)
    }
    private val playbackCommands = PlaybackCommandHandler(
        orchestrator = controller.playbackOrchestratorPort,
        device = controller.deviceGateway,
        config = config,
    )
    private val deviceCommandLimiter = ConnectionCommandLimiter(
        maxCommands = MAX_DEVICE_COMMANDS_PER_SECOND,
        windowMillis = 1_000L,
    )
    /** 串行化设备动作，但不阻塞消息循环读取确认消息。 */
    private val deviceCommandMutex = Mutex()
    /** 直控危险动作确认门；电视本地确认是必需条件，手机可以补充或否决。 */
    private val directRemoteGate = DeferredConfirmationGate(
        send = ::sendMessage,
        timeoutMs = config.agentConfirmationTimeoutMillis,
    )
    private val directConfirmationGate = CompositeConfirmationGate(
        remote = directRemoteGate,
        local = controller.localConfirmationGate,
    )
    /**
     * 最近一次入站帧的时间，用于判定僵死连接。
     *
     * Ktor 的 DefaultWebSocketSession 会在内部消耗原生 Ping/Pong 帧，应用层看不到 Pong，
     * 所以手机网页改用 [ClientMessage.Ping] 心跳帧，服务端每收到一帧就刷新这里。
     */
    private val lastActivityMillis = AtomicLong(controller.clock.nowMillis())
    /** 连接自身的作用域；设备被移除时用它主动关闭连接。 */
    private var connectionScope: CoroutineScope? = null
    private var opened = false
    private var unauthenticatedSlotHeld = false

    /** 播放编排可能持续数十秒，放到独立协程避免阻塞保活和后续消息。 */
    private var playJob: Job? = null

    /** Agent 慢路径任务；与播放任务互斥。 */
    private var agentHandler: AgentCommandHandler? = null

    /** 直控设备动作子协程；连接关闭时统一取消，避免等待确认超时。 */
    private val deviceJobs = mutableSetOf<Job>()

    suspend fun run(): Unit = coroutineScope {
        connectionScope = this
        if (!controller.tryAcquireUnauthenticatedConnection()) {
            rejectAndClose("未认证连接数过多，请稍后再试", CloseReason.Codes.TRY_AGAIN_LATER.code)
            return@coroutineScope
        }
        unauthenticatedSlotHeld = true
        val keepAliveJob = launch { keepAliveLoop() }
        try {
            if (authenticate()) {
                // 播放任务挂在外层作用域，消息循环退出后由 cleanup 立即取消。
                runMessageLoop(this)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            runCatching { sendMessage(ServerMessage.Error("连接异常，请重新连接")) }
        } finally {
            keepAliveJob.cancel()
            cleanup()
        }
    }

    private suspend fun authenticate(): Boolean {
        val cookieOutcome = if (cookieToken != null) {
            authenticateWithToken(cookieToken)
        } else {
            AuthOutcome.INVALID
        }
        return when (cookieOutcome) {
            AuthOutcome.SUCCESS -> true
            AuthOutcome.INVALID -> authenticateFromFirstFrame()
        }
    }

    private suspend fun authenticateFromFirstFrame(): Boolean {
        val firstFrame = withTimeoutOrNull(config.authTimeoutMillis) {
            session.incoming.receive()
        }
        if (firstFrame == null) {
            rejectAndClose("连接未在规定时间内认证，已关闭", UNAUTHORIZED_CLOSE_CODE)
            return false
        }
        val firstMessage = decodeClientMessage(firstFrame)
        if (firstMessage !is ClientMessage.Auth) {
            rejectAndClose("首条消息必须是认证消息", UNAUTHORIZED_CLOSE_CODE)
            return false
        }
        return when (authenticateWithToken(firstMessage.session)) {
            AuthOutcome.SUCCESS -> true
            AuthOutcome.INVALID -> {
                rejectAndClose("认证失败，请重新扫码", UNAUTHORIZED_CLOSE_CODE)
                false
            }
        }
    }

    private suspend fun authenticateWithToken(rawCredential: String): AuthOutcome {
        // 凭据命中即登记设备连接：不同设备互不影响，同一设备的新连接顶替旧连接。
        val device = controller.authenticateDevice(rawCredential) ?: return AuthOutcome.INVALID
        controller.beginDeviceConnection(device.id, connectionId, ::requestCloseByServer)
        opened = true
        agentHandler = AgentCommandHandler(
            controller = controller,
            config = config,
            connectionId = connectionId,
            // 对话历史与任务都挂在设备上，断线重连后仍能读到同一份上下文。
            conversationId = device.id,
            clock = controller.clock,
            send = ::sendMessage,
        )
        releaseUnauthenticatedSlot()
        controller.onConnectionOpened()
        sendMessage(ServerMessage.State(state = "connected"))
        // 重连后立即补齐当前任务状态，避免网页空白。
        sendTaskStatus()
        return AuthOutcome.SUCCESS
    }

    private suspend fun runMessageLoop(playScope: CoroutineScope) {
        for (frame in session.incoming) {
            lastActivityMillis.set(controller.clock.nowMillis())
            if (!controller.isControlOwner(connectionId)) {
                rejectAndClose("控制权已被同一设备的新连接接管")
                break
            }
            if (handleFrame(frame, playScope) == FrameResult.STOP) {
                break
            }
        }
    }

    private suspend fun handleFrame(
        frame: Frame,
        scope: CoroutineScope,
    ): FrameResult = when (frame) {
        is Frame.Text -> {
            val message = decodeClientMessage(frame)
            if (message is ClientMessage.Play) {
                startPlay(scope, message)
            } else {
                handleClientMessage(message, scope)
            }
            FrameResult.CONTINUE
        }

        is Frame.Binary -> {
            sendMessage(ServerMessage.Error("仅支持文本消息"))
            FrameResult.CONTINUE
        }

        is Frame.Ping -> {
            runCatching { session.send(Frame.Pong(frame.data)) }
            FrameResult.CONTINUE
        }

        is Frame.Close -> {
            runCatching { session.close() }
            FrameResult.STOP
        }

        else -> FrameResult.CONTINUE
    }

    private suspend fun startPlay(scope: CoroutineScope, message: ClientMessage.Play) {
        if (playJob?.isActive == true) {
            sendMessage(ServerMessage.Error("已有播放任务正在进行，请稍后再试"))
            return
        }
        if (agentHandler?.isActive() == true) {
            sendMessage(ServerMessage.Error("Agent 任务正在进行，请稍后再试", "DEVICE_BUSY"))
            return
        }
        if (!controller.acquireDeviceTask(connectionId, DeviceTaskKind.PLAY)) {
            val owner = controller.activeDeviceTaskOwner()?.deviceName
            val detail = owner?.let { "电视正在执行「$it」的任务，请稍后再试" }
                ?: "电视正在执行其他任务，请稍后再试"
            sendMessage(ServerMessage.Error(detail, "DEVICE_BUSY"))
            return
        }
        val startedJob = scope.launch {
            if (!controller.isControlOwner(connectionId)) {
                return@launch
            }
            handlePlay(message)
        }
        startedJob.invokeOnCompletion {
            controller.releaseDeviceTask(connectionId, DeviceTaskKind.PLAY)
            if (playJob === startedJob) {
                playJob = null
            }
        }
        playJob = startedJob
    }

    private suspend fun handleClientMessage(message: ClientMessage?, scope: CoroutineScope) {
        when (message) {
            null -> sendMessage(ServerMessage.Error("无法识别的消息"))
            // 已认证后重复 auth 直接忽略，避免旧客户端误判状态。
            is ClientMessage.Auth -> Unit
            // 心跳只回 pong：活动时间已在消息循环里刷新，不进入业务处理也不写日志。
            is ClientMessage.Ping -> sendMessage(ServerMessage.Pong)
            is ClientMessage.Text -> handleText(message.text, scope)
            is ClientMessage.Cancel -> {
                controller.onCancelRequested(clientIp)
                controller.updateTaskStatus("cancelled", "已收到取消请求")
                val handler = agentHandler
                if (handler != null) {
                    handler.cancel()
                } else {
                    sendMessage(ServerMessage.State(state = "cancelled", detail = "已收到取消请求"))
                }
                playJob?.cancel()
                playJob = null
            }

            is ClientMessage.Confirm -> {
                val handler = agentHandler
                val agentHandled = handler != null && handler.confirm(message.id, message.approved)
                if (!agentHandled && !directRemoteGate.resolve(message.id, message.approved)) {
                    sendMessage(
                        ServerMessage.Error(
                            "没有待确认的操作",
                            "NO_PENDING_CONFIRMATION",
                        ),
                    )
                }
            }

            is ClientMessage.Answer -> {
                val handler = agentHandler
                if (handler == null || !handler.answer(message.id, message.answer)) {
                    sendMessage(
                        ServerMessage.Error(
                            "没有待回答的提问",
                            "NO_PENDING_QUESTION",
                        ),
                    )
                }
            }

            is ClientMessage.Device -> {
                val job = scope.launch {
                    // 设备动作可能等待确认；放到子协程避免阻塞消息循环读取 confirm。
                    deviceCommandMutex.withLock { handleDeviceCommand(message) }
                }
                synchronized(deviceJobs) { deviceJobs += job }
                job.invokeOnCompletion {
                    synchronized(deviceJobs) { deviceJobs -= job }
                }
            }
            is ClientMessage.Search -> handleSearch(message)
            is ClientMessage.Play -> startPlay(scope, message)
            is ClientMessage.PlaybackAction -> handlePlaybackAction(message)
        }
    }

    private suspend fun handlePlay(message: ClientMessage.Play) {
        val validationError = playbackCommands.playValidationError(message)
        if (validationError != null) {
            controller.updateTaskStatus("error", validationError)
            sendMessage(ServerMessage.Error(validationError))
            return
        }
        if (!playbackCommands.allowPlay(controller.nowMillis())) {
            controller.updateTaskStatus("error", "播放请求过于频繁")
            sendMessage(ServerMessage.PlaybackState(playbackCommands.playRateLimited()))
            return
        }
        val keyword = message.keyword?.trim()?.takeIf { it.isNotEmpty() }
        val cached = if (keyword != null) {
            controller.latestSearch(keyword)
        } else {
            controller.latestSearchAny()
        }
        val playbackDetail = keyword?.let { "正在搜索：$it" } ?: "正在播放已选结果"
        controller.updateTaskStatus("playback", playbackDetail)
        sendMessage(
            ServerMessage.State(
                state = "playback",
                detail = playbackDetail,
            ),
        )
        val result = playbackCommands.play(
            message = message,
            cachedSearch = cached,
            isActive = { controller.isControlOwner(connectionId) },
        ) { progress ->
            sendMessage(
                ServerMessage.PlaybackState(
                    progress.toDto(config.fastForwardSupported),
                ),
            )
        }
        sendMessage(
            ServerMessage.PlaybackState(result.toDto(config.fastForwardSupported)),
        )
        // 控制权被同一会话的新连接接管后，旧播放任务不能覆盖新连接的状态。
        val ownsControl = controller.isControlOwner(connectionId)
        if (result.success) {
            val title = result.title ?: "节目"
            val episode = result.episode ?: 1
            val summary = "已开始播放《$title》第 $episode 集"
            if (ownsControl) {
                controller.updateTaskStatus("done", summary)
            }
            sendMessage(ServerMessage.TaskDone(summary))
        } else if (ownsControl) {
            controller.updateTaskStatus("error", result.error ?: "播放失败")
        }
    }

    private suspend fun handlePlaybackAction(message: ClientMessage.PlaybackAction) {
        val validationError = playbackCommands.actionValidationError(message.action)
        if (validationError != null) {
            sendMessage(ServerMessage.Error(validationError))
            return
        }
        if (!playbackCommands.allowAction(controller.nowMillis())) {
            sendMessage(ServerMessage.PlaybackState(playbackCommands.actionRateLimited()))
            return
        }
        sendMessage(ServerMessage.PlaybackState(playbackCommands.executeAction(message.action)))
    }

    private suspend fun handleSearch(message: ClientMessage.Search) {
        val keyword = message.keyword.trim()
        val validationError = searchCommands.validationError(keyword)
        if (validationError != null) {
            sendMessage(ServerMessage.Error(validationError))
            return
        }
        if (!searchCommands.allow(controller.nowMillis())) {
            sendMessage(ServerMessage.SearchResult(searchCommands.rateLimited(keyword)))
            return
        }
        sendMessage(ServerMessage.State(state = "searching", detail = keyword))
        sendMessage(ServerMessage.SearchResult(searchCommands.search(keyword)))
    }

    private suspend fun handleDeviceCommand(message: ClientMessage.Device) {
        // Agent 或播放任务执行期间禁止手动操作设备，避免动作交错。
        if (message.action != DeviceActionNames.STATUS &&
            controller.activeDeviceTask(connectionId) != null
        ) {
            sendMessage(
                ServerMessage.ActionResult(
                    action = message.action,
                    success = false,
                    error = "电视正在执行其他任务，请稍后再试",
                ),
            )
            return
        }
        val allowed = message.action == DeviceActionNames.STATUS ||
            deviceCommandLimiter.allow(controller.nowMillis())
        if (!allowed) {
            sendMessage(
                ServerMessage.ActionResult(
                    action = message.action,
                    success = false,
                    error = "操作过于频繁，请稍后再试",
                ),
            )
            return
        }
        if (message.action != DeviceActionNames.STATUS &&
            !confirmDirectActionIfDangerous(message)
        ) {
            return
        }
        val response = deviceCommands.execute(message)
        if (message.action != DeviceActionNames.STATUS) {
            logDirectAction(message, response)
        }
        sendMessage(response)
    }

    /**
     * 直控设备动作与 Agent 走同一套危险分类和确认门。
     * 危险动作被拒绝时返回结构化错误，不执行任何设备操作。
     */
    private suspend fun confirmDirectActionIfDangerous(message: ClientMessage.Device): Boolean {
        val call = message.toAgentToolCall()
        val danger = DangerousActionClassifier.classify(
            call,
            deviceCommands.lastObservation,
            controller.activeAppPlugin?.dangerousSemantics.orEmpty(),
        ) ?: return true
        val request = AgentConfirmationRequest(
            id = UUID.randomUUID().toString(),
            action = SensitiveTextRedactor.redact(danger.action) ?: danger.action,
            reason = SensitiveTextRedactor.redact(danger.reason) ?: danger.reason,
        )
        controller.auditLogger.log(
            AuditEvent(
                timestampMs = controller.clock.nowMillis(),
                path = AuditPath.SYSTEM,
                type = AuditEventType.CONFIRM_REQUEST,
                tool = message.action,
                resultSummary = request.reason,
                confirmationId = request.id,
            ),
        )
        val decision = try {
            directConfirmationGate.requestDecision(request)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            AgentConfirmationDecision.DENIED
        }
        sendMessage(
            ServerMessage.ConfirmResult(
                id = request.id,
                result = decision.name.lowercase(),
                approved = decision == AgentConfirmationDecision.APPROVED,
                action = request.action,
            ),
        )
        controller.auditLogger.log(
            AuditEvent(
                timestampMs = controller.clock.nowMillis(),
                path = AuditPath.SYSTEM,
                type = AuditEventType.CONFIRM_RESULT,
                tool = message.action,
                resultSummary = request.action,
                success = decision == AgentConfirmationDecision.APPROVED,
                confirmationId = request.id,
                detail = decision.name,
            ),
        )
        if (decision == AgentConfirmationDecision.APPROVED) {
            return true
        }
        controller.auditLogger.log(
            AuditEvent(
                timestampMs = controller.clock.nowMillis(),
                path = AuditPath.SYSTEM,
                type = AuditEventType.ACTION,
                tool = message.action,
                argumentsSummary = directArgumentsSummary(message),
                resultSummary = "用户拒绝",
                success = false,
                detail = decision.name,
            ),
        )
        sendMessage(
            ServerMessage.ActionResult(
                action = message.action,
                success = false,
                error = "用户拒绝",
            ),
        )
        return false
    }

    /** 所有直控动作都写审计；截图和观测不记录节点原文。 */
    private fun logDirectAction(
        message: ClientMessage.Device,
        response: ServerMessage,
    ) {
        val success = (response as? ServerMessage.ActionResult)?.success ?: true
        val summary = when (response) {
            is ServerMessage.ActionResult -> response.error ?: "操作完成"
            is ServerMessage.Observation -> {
                if (response.observation.error != null) {
                    response.observation.error
                } else {
                    "已读取界面，节点数=${response.observation.nodes.size}"
                }
            }

            is ServerMessage.Screenshot -> {
                response.screenshot.error ?: if (response.screenshot.isBlack) "截图黑屏" else "截图完成"
            }

            else -> "操作完成"
        }
        controller.auditLogger.log(
            AuditEvent(
                timestampMs = controller.clock.nowMillis(),
                path = AuditPath.SYSTEM,
                type = AuditEventType.ACTION,
                tool = message.action,
                argumentsSummary = directArgumentsSummary(message),
                resultSummary = summary,
                success = success,
            ),
        )
    }

    private fun directArgumentsSummary(message: ClientMessage.Device): String =
        SensitiveTextRedactor.redact(message.toAgentToolCall().arguments.toString()).orEmpty()

    private fun ClientMessage.Device.toAgentToolCall(): AgentToolCall = AgentToolCall(
        name = action,
        arguments = buildJsonObject {
            nodeId?.let { put("nodeId", it) }
            x?.let { put("x", it) }
            y?.let { put("y", it) }
            key?.let { put("key", it) }
            text?.let { put("text", it) }
            put("submit", submit)
            packageName?.let { put("packageName", it) }
        },
    )

    private suspend fun handleText(text: String, scope: CoroutineScope) {
        when {
            text.isBlank() -> sendMessage(ServerMessage.Error("文字内容不能为空"))
            text.length > MAX_TEXT_LENGTH -> {
                sendMessage(ServerMessage.Error("文字不能超过 $MAX_TEXT_LENGTH 个字符"))
            }

            else -> {
                controller.onTextReceived(text)
                sendMessage(ServerMessage.State(state = "received", detail = text))
                // 已配置 LLM 时把文字交给 Agent 慢路径；否则保留回显并给出明确错误。
                if (controller.llmClient != null) {
                    agentHandler?.start(scope, text)
                } else {
                    controller.updateTaskStatus("error", "LLM 未配置")
                    sendMessage(
                        ServerMessage.Error(
                            "LLM 未配置，请在电视端设置 base_url、api_key 和 model",
                            "LLM_NOT_CONFIGURED",
                        ),
                    )
                }
            }
        }
    }

    /**
     * 心跳循环：只要还收到入站帧就不踢人，超过 [TvAgentConfig.webSocketHeartbeatTimeoutMillis] 无帧则关闭。
     *
     * 不再按「无业务帧」判空闲：手机放着不动也会按间隔发 [ClientMessage.Ping]，
     * 而真正断网的连接会因为心跳消失被这里清掉，之后由手机端退避重连。
     */
    private suspend fun keepAliveLoop() {
        while (true) {
            delay(config.webSocketHeartbeatIntervalMillis)
            val idleMillis = controller.clock.nowMillis() - lastActivityMillis.get()
            if (idleMillis >= config.webSocketHeartbeatTimeoutMillis) {
                runCatching { rejectAndClose("连接心跳超时，已关闭", HEARTBEAT_CLOSE_CODE) }
                break
            }
            // 顺带发一帧原生 Ping，让还在但没发流的对端及时暴露 TCP 层断开。
            runCatching { session.send(Frame.Ping(ByteArray(0))) }
        }
    }

    private suspend fun cleanup() {
        val playWasActive = playJob?.isActive == true
        val ownsControl = controller.isControlOwner(connectionId)
        playJob?.cancel()
        playJob = null
        synchronized(deviceJobs) {
            deviceJobs.toList().forEach { it.cancel() }
            deviceJobs.clear()
        }
        if (playWasActive && ownsControl) {
            controller.updateTaskStatus("cancelled", "连接已断开，播放任务已取消")
        }
        controller.releaseDeviceTask(connectionId, DeviceTaskKind.PLAY)
        agentHandler?.dispose()
        agentHandler = null
        releaseUnauthenticatedSlot()
        controller.endDeviceConnection(connectionId)
        if (opened) {
            controller.onConnectionClosed("手机连接已断开")
        }
        runCatching { session.close() }
    }

    private fun releaseUnauthenticatedSlot() {
        if (unauthenticatedSlotHeld) {
            unauthenticatedSlotHeld = false
            controller.releaseUnauthenticatedConnection()
        }
    }

    /**
     * 服务端主动断开连接：设备被移除、被淘汰，或被同一设备的新连接顶替时调用。
     *
     * 关闭码由 [DeviceCloseReason] 决定，手机端据此区分「重新扫码」与「不需要重连」。
     */
    private fun requestCloseByServer(reason: DeviceCloseReason) {
        val scope = connectionScope ?: return
        scope.launch { runCatching { rejectAndClose(reason.message, reason.closeCode) } }
    }

    private suspend fun sendMessage(message: ServerMessage) {
        session.send(Frame.Text(ProtocolJson.encodeToString(ServerMessage.serializer(), message)))
    }

    private suspend fun sendTaskStatus() {
        val status = controller.taskStatus.value
        sendMessage(
            ServerMessage.TaskStatus(
                state = status.state,
                detail = status.detail,
                updatedAtMillis = status.updatedAtMillis,
            ),
        )
    }

    private suspend fun rejectAndClose(
        message: String,
        code: Short = CloseReason.Codes.VIOLATED_POLICY.code,
    ) {
        runCatching { sendMessage(ServerMessage.Error(message)) }
        runCatching { session.close(CloseReason(code, message)) }
    }

    private fun decodeClientMessage(frame: Frame): ClientMessage? {
        if (frame !is Frame.Text) {
            return null
        }
        return runCatching {
            ProtocolJson.decodeFromString(ClientMessage.serializer(), frame.readText())
        }.getOrNull()
    }
}

private enum class AuthOutcome {
    SUCCESS,
    INVALID,
}

private enum class FrameResult {
    CONTINUE,
    STOP,
}
