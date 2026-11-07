package com.ohmytv.server

import com.ohmytv.core.session.SessionValidation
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
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

private const val MAX_TEXT_LENGTH: Int = 1_000
private const val MAX_DEVICE_COMMANDS_PER_SECOND: Int = 10
private const val WS_PING_PERIOD_MILLIS: Long = 10_000L
private const val WS_TIMEOUT_MILLIS: Long = 30_000L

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
    private val searchCommands = SearchCommandHandler(controller.searchGateway) { keyword, outcome ->
        controller.rememberSearch(keyword, outcome)
    }
    private val playbackCommands = PlaybackCommandHandler(
        orchestrator = controller.playbackOrchestrator,
        device = controller.deviceGateway,
        config = config,
    )
    private val deviceCommandLimiter = ConnectionCommandLimiter(
        maxCommands = MAX_DEVICE_COMMANDS_PER_SECOND,
        windowMillis = 1_000L,
    )
    private val lastActivityMillis = AtomicLong(System.currentTimeMillis())
    private val sessionExpiresAtMillis = AtomicLong(0L)
    private var opened = false
    private var unauthenticatedSlotHeld = false

    /** 播放编排可能持续数十秒，放到独立协程避免阻塞保活和后续消息。 */
    private var playJob: Job? = null

    /** Agent 慢路径任务；与播放任务互斥。 */
    private var agentHandler: AgentCommandHandler? = null

    suspend fun run(): Unit = coroutineScope {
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
            AuthOutcome.REJECTED -> false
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

            AuthOutcome.REJECTED -> false
        }
    }

    private suspend fun authenticateWithToken(rawSessionToken: String): AuthOutcome {
        val validation = controller.validateSession(rawSessionToken)
        if (validation !is SessionValidation.Valid) {
            return AuthOutcome.INVALID
        }
        if (!controller.beginControl(validation.sessionId, connectionId)) {
            rejectAndClose("已有其他设备正在控制电视")
            return AuthOutcome.REJECTED
        }
        opened = true
        sessionExpiresAtMillis.set(validation.expiresAtMillis)
        agentHandler = AgentCommandHandler(
            controller = controller,
            config = config,
            connectionId = connectionId,
            conversationId = validation.sessionId,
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
            lastActivityMillis.set(System.currentTimeMillis())
            if (!controller.isControlOwner(connectionId)) {
                rejectAndClose("控制权已被同一会话的新连接接管")
                break
            }
            if (sessionExpired()) {
                rejectAndClose("会话已过期，请重新扫码", UNAUTHORIZED_CLOSE_CODE)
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
            sendMessage(ServerMessage.Error("电视正在执行其他任务，请稍后再试", "DEVICE_BUSY"))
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
                if (handler != null) {
                    handler.confirm(message.id, message.approved)
                } else {
                    sendMessage(ServerMessage.Error("没有待确认的操作", "NO_PENDING_CONFIRMATION"))
                }
            }

            is ClientMessage.Device -> handleDeviceCommand(message)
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
        sendMessage(deviceCommands.execute(message))
    }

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

    private suspend fun keepAliveLoop() {
        while (true) {
            delay(WS_PING_PERIOD_MILLIS)
            if (sessionExpired()) {
                runCatching { rejectAndClose("会话已过期，请重新扫码", UNAUTHORIZED_CLOSE_CODE) }
                break
            }
            if (System.currentTimeMillis() - lastActivityMillis.get() >= WS_TIMEOUT_MILLIS) {
                runCatching { rejectAndClose("连接超时，已关闭") }
                break
            }
            runCatching { session.send(Frame.Ping(ByteArray(0))) }
        }
    }

    private suspend fun cleanup() {
        val playWasActive = playJob?.isActive == true
        val ownsControl = controller.isControlOwner(connectionId)
        playJob?.cancel()
        playJob = null
        if (playWasActive && ownsControl) {
            controller.updateTaskStatus("cancelled", "连接已断开，播放任务已取消")
        }
        controller.releaseDeviceTask(connectionId, DeviceTaskKind.PLAY)
        agentHandler?.dispose()
        agentHandler = null
        releaseUnauthenticatedSlot()
        controller.endControl(connectionId)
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

    private fun sessionExpired(): Boolean {
        val expiresAt = sessionExpiresAtMillis.get()
        return expiresAt > 0 && controller.nowMillis() >= expiresAt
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
    REJECTED,
}

private enum class FrameResult {
    CONTINUE,
    STOP,
}
