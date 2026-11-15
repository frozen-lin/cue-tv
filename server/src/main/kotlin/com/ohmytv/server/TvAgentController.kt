package com.ohmytv.server
import com.ohmytv.server.support.ConnectionCommandLimiter
import com.ohmytv.server.support.IpRateLimiter
import com.ohmytv.server.support.UnauthenticatedConnectionLimiter

import com.ohmytv.core.agent.AgentConfirmationGate
import com.ohmytv.core.agent.AgentTurn
import com.ohmytv.core.apps.ActiveAppPlugin
import com.ohmytv.core.apps.TvAppPlugin
import com.ohmytv.core.asr.AsrClient
import com.ohmytv.core.asr.AsrSettingsRepository
import com.ohmytv.core.audit.AuditLogger
import com.ohmytv.core.audit.NoopAuditLogger
import com.ohmytv.core.cache.TaskCache
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.EmptyInstalledAppsProvider
import com.ohmytv.core.device.InstalledAppsProvider
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.ModelCatalogCache
import com.ohmytv.core.llm.ModelCatalogGateway
import com.ohmytv.core.llm.ModelCatalogService
import com.ohmytv.core.llm.OpenAiCompatibleLlmClient
import com.ohmytv.core.llm.OpenAiCompatibleModelCatalogClient
import com.ohmytv.core.pairing.IssuedPairingToken
import com.ohmytv.core.pairing.PairingFailure
import com.ohmytv.core.pairing.PairingResult
import com.ohmytv.core.pairing.PairingTokenStore
import com.ohmytv.core.playback.PlaybackOrchestratorPort
import com.ohmytv.core.playback.PlaybackRunner
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.search.SearchOutcome
import com.ohmytv.core.session.ControlSessionRegistry
import com.ohmytv.core.session.SessionStore
import com.ohmytv.core.session.SessionValidation
import com.ohmytv.core.settings.LlmConfigTester
import com.ohmytv.core.settings.LlmSettings
import com.ohmytv.core.settings.OpenAiCompatibleConfigTester
import com.ohmytv.core.settings.ProfileRepository
import com.ohmytv.core.settings.SettingsRepository
import com.ohmytv.core.status.AccessibilityEnabler
import com.ohmytv.core.status.RuntimeStatusProvider
import com.ohmytv.core.time.Clock
import com.ohmytv.core.vision.VisionClient
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.InputStream

/** TV 端连接状态，供 Android UI 直接展示。 */
enum class TvConnectionState {
    AWAITING_PAIRING,
    PAIRED,
    CONNECTED,
    DISCONNECTED,
}

/** 暴露给 TV 端 UI 的事件。 */
sealed interface TvAgentEvent {
    data class PairingSucceeded(val clientIp: String) : TvAgentEvent

    data class PairingRejected(val message: String) : TvAgentEvent

    data class TextReceived(val text: String) : TvAgentEvent

    data class CancelRequested(val clientIp: String) : TvAgentEvent

    data class SessionClosed(val reason: String) : TvAgentEvent

    data class ServerFailed(val message: String) : TvAgentEvent
}

sealed interface PairingOutcome {
    data class Success(
        val sessionToken: String,
        val sessionExpiresAtMillis: Long,
    ) : PairingOutcome

    data class Failure(
        val reason: PairingFailure,
        val message: String,
    ) : PairingOutcome
}

/** 设备任务的互斥类型：同一连接同一时间只允许一个播放或 Agent 任务。 */
enum class DeviceTaskKind {
    PLAY,
    AGENT,
}

/** 最近一次任务的展示状态，WebSocket 重连时推送给手机。 */
data class TaskStatusSnapshot(
    val state: String = "idle",
    val detail: String? = null,
    val updatedAtMillis: Long = 0L,
)

private const val MAX_AGENT_TURNS: Int = 6
private const val MAX_AGENT_SESSIONS: Int = 32

/**
 * 服务器状态中心。
 *
 * Ktor 路由只负责协议转换，配对、会话、单连接闸门和 UI 事件都收敛在这里。
 * 该对象不依赖 Android，可在 JVM 测试宿主与应用中复用。
 */
class TvAgentController(
    val clock: Clock,
    val config: TvAgentConfig = TvAgentConfig(),
    /** 控制通道。网页设备指令和后续 Agent 循环共用同一个网关。 */
    val deviceGateway: DeviceGateway? = null,
    /** Agent 慢路径使用的 LLM；可在运行时替换。 */
    llmClient: LlmClient? = null,
    /** 影视仓搜索适配器。网页搜索与后续 Agent 循环共用。 */
    val searchGateway: SearchGateway? = null,
    /** 确定性起播编排端口。网页播放命令与后续 Agent 循环共用，与搜索网关对称。 */
    val playbackOrchestratorPort: PlaybackOrchestratorPort? = null,
    /** Agent 起播入口；默认包装 [playbackOrchestratorPort]，测试可注入假实现。 */
    playbackRunner: PlaybackRunner? = null,
    /** 成功路径缓存；为空时 Agent 只走慢路径。 */
    val taskCache: TaskCache? = null,
    /** 目标应用版本，用于缓存失效判断；由 app 运行时从 PackageManager 读取。 */
    val targetAppVersion: String? = null,
    /** LLM 配置仓库；为 null 时配置接口不可用。 */
    val settingsRepository: SettingsRepository? = null,
    /** 多份配置档案仓库；模型目录按档案解析已保存的 Key。 */
    val profileRepository: ProfileRepository? = null,
    /** 单份语音识别配置仓库；为 null 时 /api/asr 返回 503。 */
    val asrSettingsRepository: AsrSettingsRepository? = null,
    /** 语音识别客户端；为 null 时 POST /api/asr 返回 503。 */
    val asrClient: AsrClient? = null,
    /** 模型目录服务；测试可注入假实现。 */
    modelCatalog: ModelCatalogGateway? = null,
    /** Android 层提供的 Shizuku、无障碍、包名和网络状态。 */
    val statusProvider: RuntimeStatusProvider? = null,
    /** 启用无障碍服务的能力；为 null 时手机页面的启用接口不可用。 */
    val accessibilityEnabler: AccessibilityEnabler? = null,
    /** 手机 App APK 提供者；为 null 时下载入口返回 404。 */
    val phoneAppApkProvider: (() -> InputStream?)? = null,
    /** 配置测试器；测试可注入假实现。 */
    llmConfigTester: LlmConfigTester? = null,
    /** TV 端确认层；与手机网页确认同时等待，先返回者生效。 */
    val localConfirmationGate: AgentConfirmationGate? = null,
    /** 审计日志；默认不记录。 */
    val auditLogger: AuditLogger = NoopAuditLogger,
    /** 可选视觉模型；为 null 时截图和观测返回结构化“视觉模型未配置”。 */
    visionClient: VisionClient? = null,
    /** 当前激活的应用插件；为 null 时 Agent 只有通用工具。 */
    val activeAppPlugin: TvAppPlugin? = null,
    /** 已安装可启动应用清单；为 null 时 launch_app 只能按包名启动。 */
    val installedApps: InstalledAppsProvider = EmptyInstalledAppsProvider,
    /** 已安装并可用的全部插件；第一个为主插件，其余按前台应用贡献知识与工具。 */
    val activeAppPlugins: List<ActiveAppPlugin> = emptyList(),
) {
    @Volatile
    var visionClient: VisionClient? = visionClient
        private set

    /** 运行时注入或替换视觉模型；传 null 表示关闭视觉回退。 */
    fun updateVisionClient(client: VisionClient?) {
        visionClient = client
    }
    @Volatile
    var llmClient: LlmClient? = llmClient
        private set

    /** Agent 使用的高层起播入口。 */
    val playbackRunner: PlaybackRunner? = playbackRunner
        ?: playbackOrchestratorPort?.let { port ->
            PlaybackRunner { request, isActive ->
                port.play(request, null, isActive)
            }
        }

    private val pairingStore = PairingTokenStore(clock, config.pairingTtlMillis)
    private val sessionStore = SessionStore(clock, config.sessionTtlMillis)
    private val controlRegistry = ControlSessionRegistry()
    private val pairingRateLimiter = IpRateLimiter(clock, maxRequests = 10, windowMillis = 60_000L)
    private val webSocketRateLimiter = IpRateLimiter(clock, maxRequests = 30, windowMillis = 60_000L)
    private val configRateLimiter = IpRateLimiter(clock, maxRequests = 30, windowMillis = 60_000L)
    private val unauthenticatedConnections = UnauthenticatedConnectionLimiter(maxConnections = 8)
    private val agentTurns = mutableMapOf<String, List<AgentTurn>>()
    private val deviceTasks = mutableMapOf<String, DeviceTaskKind>()

    private val _pairingToken = MutableStateFlow<String?>(null)
    val pairingToken: StateFlow<String?> = _pairingToken.asStateFlow()

    private val _pairingExpiresAtMillis = MutableStateFlow<Long?>(null)
    val pairingExpiresAtMillis: StateFlow<Long?> = _pairingExpiresAtMillis.asStateFlow()

    private val _lastText = MutableStateFlow<String?>(null)
    val lastText: StateFlow<String?> = _lastText.asStateFlow()

    private val _connection = MutableStateFlow(TvConnectionState.AWAITING_PAIRING)
    val connection: StateFlow<TvConnectionState> = _connection.asStateFlow()

    private val _serverError = MutableStateFlow<String?>(null)
    val serverError: StateFlow<String?> = _serverError.asStateFlow()

    private val _events = MutableSharedFlow<TvAgentEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<TvAgentEvent> = _events.asSharedFlow()

    private val _taskStatus = MutableStateFlow(TaskStatusSnapshot())
    val taskStatus: StateFlow<TaskStatusSnapshot> = _taskStatus.asStateFlow()

    /** 配置测试器；未注入时使用真实的 OpenAI 兼容实现。 */
    val llmConfigTester: LlmConfigTester =
        llmConfigTester ?: OpenAiCompatibleConfigTester()

    /** 模型目录；未注入时使用真实客户端和按档案的 10 分钟缓存。 */
    val modelCatalog: ModelCatalogGateway =
        modelCatalog ?: ModelCatalogService(
            client = OpenAiCompatibleModelCatalogClient(),
            cache = ModelCatalogCache(clock),
            clock = clock,
        )

    @Volatile
    private var latestSearchKeyword: String? = null

    @Volatile
    private var latestSearchOutcome: SearchOutcome? = null

    /** 记录最近一次搜索，播放命令可以复用结果，避免重复搜索。 */
    fun rememberSearch(keyword: String, outcome: SearchOutcome) {
        latestSearchKeyword = keyword
        latestSearchOutcome = outcome
    }

    /** 仅当关键词匹配时复用，避免拿旧关键词的结果起播。 */
    fun latestSearch(keyword: String): SearchOutcome? =
        if (latestSearchKeyword == keyword) latestSearchOutcome else null

    /** 已选卡片起播时可以复用最近一次搜索的卡片标题。 */
    fun latestSearchAny(): SearchOutcome? = latestSearchOutcome

    /** 运行时替换 LLM 客户端；传 null 表示关闭 Agent 慢路径。 */
    fun updateLlmClient(client: LlmClient?) {
        llmClient = client
    }

    /** 按配置构造 LLM 客户端；配置不完整时关闭 Agent 慢路径。 */
    fun applyLlmSettings(settings: LlmSettings?) {
        val complete = settings?.takeIf { it.isComplete() }
        val client = complete?.let {
            runCatching {
                OpenAiCompatibleLlmClient(
                    baseUrl = it.baseUrl,
                    apiKey = it.apiKey,
                    model = it.model,
                )
            }.getOrNull()
        }
        updateLlmClient(client)
    }

    /** 记录最近任务状态；重连时由 WebSocket 处理器推送给手机。 */
    fun updateTaskStatus(state: String, detail: String? = null) {
        _taskStatus.value = TaskStatusSnapshot(
            state = state,
            detail = detail,
            updatedAtMillis = clock.nowMillis(),
        )
    }


    /** 读取会话最近六轮 Agent 对话。 */
    fun agentHistory(conversationId: String): List<AgentTurn> = synchronized(agentTurns) {
        agentTurns[conversationId].orEmpty()
    }

    /** 记录一轮 Agent 对话，只保留最近六轮。 */
    fun recordAgentTurn(conversationId: String, turn: AgentTurn) {
        synchronized(agentTurns) {
            agentTurns[conversationId] =
                (agentTurns[conversationId].orEmpty() + turn).takeLast(MAX_AGENT_TURNS)
            if (agentTurns.size > MAX_AGENT_SESSIONS) {
                agentTurns.keys.firstOrNull()?.let { agentTurns.remove(it) }
            }
        }
    }

    fun clearAgentHistory(conversationId: String) {
        synchronized(agentTurns) { agentTurns.remove(conversationId) }
    }

    /** 占用设备任务；同一连接同一时间只允许一个播放或 Agent 任务。 */
    fun acquireDeviceTask(connectionId: String, kind: DeviceTaskKind): Boolean =
        synchronized(deviceTasks) {
            if (deviceTasks.containsKey(connectionId)) {
                false
            } else {
                deviceTasks[connectionId] = kind
                true
            }
        }

    fun releaseDeviceTask(connectionId: String, kind: DeviceTaskKind) {
        synchronized(deviceTasks) {
            if (deviceTasks[connectionId] == kind) {
                deviceTasks.remove(connectionId)
            }
        }
    }

    fun activeDeviceTask(connectionId: String): DeviceTaskKind? =
        synchronized(deviceTasks) { deviceTasks[connectionId] }

    /** 签发新的配对令牌，并更新二维码所需的明文令牌。令牌轮换不改变连接状态。 */
    fun issuePairingToken(): IssuedPairingToken {
        val issued = pairingStore.issue()
        publishPairingToken(issued)
        return issued
    }

    /** 兑换配对令牌。成功后会创建 24 小时控制会话。 */
    fun redeemPairing(rawToken: String, clientIp: String): PairingOutcome {
        return when (val result = pairingStore.redeem(rawToken, clientIp)) {
            is PairingResult.Success -> {
                val session = sessionStore.create()
                // 已使用的二维码立即换成新令牌，避免电视长时间展示失效二维码。
                publishPairingToken(pairingStore.issue())
                // 已有手机在控制时，新设备的配对不能把界面状态改回“等待连接”。
                if (_connection.value != TvConnectionState.CONNECTED) {
                    _connection.value = TvConnectionState.PAIRED
                }
                _events.tryEmit(TvAgentEvent.PairingSucceeded(clientIp))
                PairingOutcome.Success(
                    sessionToken = session.token,
                    sessionExpiresAtMillis = session.expiresAtMillis,
                )
            }

            is PairingResult.Failure -> {
                val message = pairingFailureMessage(result.reason)
                _events.tryEmit(TvAgentEvent.PairingRejected(message))
                PairingOutcome.Failure(reason = result.reason, message = message)
            }
        }
    }

    fun validateSession(rawToken: String): SessionValidation = sessionStore.validate(rawToken)

    fun revokeSession(rawToken: String) = sessionStore.revoke(rawToken)

    /** 尝试让某个 WebSocket 连接取得控制权。 */
    fun beginControl(sessionId: String, connectionId: String): Boolean =
        controlRegistry.tryAcquire(sessionId, connectionId)

    /** 当前连接是否仍持有控制权。同一会话的新连接接管后，旧连接会失去控制权。 */
    fun isControlOwner(connectionId: String): Boolean =
        controlRegistry.isActiveConnection(connectionId)

    /** 连接结束时释放控制权，只有持有者调用才会生效。 */
    fun endControl(connectionId: String) {
        controlRegistry.release(connectionId)
    }

    fun onConnectionOpened() {
        _connection.value = TvConnectionState.CONNECTED
    }

    fun onConnectionClosed(reason: String) {
        // 如果同一会话的新连接已经接管，旧连接的关闭不能把 UI 改回未连接。
        if (!controlRegistry.isActive() && _connection.value == TvConnectionState.CONNECTED) {
            _connection.value = TvConnectionState.DISCONNECTED
        }
        _events.tryEmit(TvAgentEvent.SessionClosed(reason))
    }

    private fun publishPairingToken(issued: IssuedPairingToken) {
        _pairingToken.value = issued.token
        _pairingExpiresAtMillis.value = issued.expiresAtMillis
    }

    fun onTextReceived(text: String) {
        _lastText.value = text
        _events.tryEmit(TvAgentEvent.TextReceived(text))
    }

    fun onCancelRequested(clientIp: String) {
        _events.tryEmit(TvAgentEvent.CancelRequested(clientIp))
    }

    fun nowMillis(): Long = clock.nowMillis()

    fun allowPairingRequest(clientIp: String): Boolean = pairingRateLimiter.allow(clientIp)

    fun allowWebSocketUpgrade(clientIp: String): Boolean = webSocketRateLimiter.allow(clientIp)

    fun allowConfigRequest(clientIp: String): Boolean = configRateLimiter.allow(clientIp)

    fun tryAcquireUnauthenticatedConnection(): Boolean =
        unauthenticatedConnections.tryAcquire()

    fun releaseUnauthenticatedConnection() {
        unauthenticatedConnections.release()
    }

    fun unauthenticatedConnectionCount(): Int = unauthenticatedConnections.activeCount()

    fun reportServerError(message: String) {
        _serverError.value = message
        _events.tryEmit(TvAgentEvent.ServerFailed(message))
    }

    fun clearServerError() {
        _serverError.value = null
    }

    private fun pairingFailureMessage(reason: PairingFailure): String = when (reason) {
        PairingFailure.UNKNOWN_TOKEN -> "配对失败：令牌无效，请重新扫码"
        PairingFailure.EXPIRED -> "配对失败：令牌已过期，请重新扫码"
        PairingFailure.ALREADY_USED -> "配对失败：令牌已被使用，请重新扫码"
        PairingFailure.IP_MISMATCH -> "配对失败：令牌与当前设备不匹配"
    }
}
