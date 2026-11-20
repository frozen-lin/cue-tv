package com.ohmytv.server
import com.ohmytv.server.support.ConnectionCommandLimiter
import com.ohmytv.server.support.IpRateLimiter
import com.ohmytv.server.support.UnauthenticatedConnectionLimiter

import com.ohmytv.core.agent.AgentConfirmationGate
import com.ohmytv.core.agent.AgentTurn
import com.ohmytv.core.apps.ActiveAppPlugin
import com.ohmytv.core.apps.DefaultAppStore
import com.ohmytv.core.apps.NoOpTargetAppServicesProvider
import com.ohmytv.core.apps.TargetAppResolver
import com.ohmytv.core.apps.TargetAppServicesProvider
import com.ohmytv.core.apps.TvAppPlugin
import com.ohmytv.core.asr.AsrClient
import com.ohmytv.core.asr.AsrSettingsRepository
import com.ohmytv.core.audit.AuditEvent
import com.ohmytv.core.audit.AuditEventType
import com.ohmytv.core.audit.AuditLogger
import com.ohmytv.core.audit.AuditPath
import com.ohmytv.core.audit.NoopAuditLogger
import com.ohmytv.core.cache.TaskCache
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.EmptyInstalledAppsProvider
import com.ohmytv.core.device.InstalledAppsProvider
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.ModelCatalogCache
import com.ohmytv.core.llm.ModelCatalogGateway
import com.ohmytv.core.llm.ModelCatalogService
import com.ohmytv.core.llm.OpenAiCompatibleLlmClient
import com.ohmytv.core.llm.OpenAiCompatibleModelCatalogClient
import com.ohmytv.core.pairing.DeviceCredential
import com.ohmytv.core.pairing.IssuedPairingToken
import com.ohmytv.core.pairing.PairedDevice
import com.ohmytv.core.pairing.PairedDeviceRegistry
import com.ohmytv.core.pairing.PairedDeviceStore
import com.ohmytv.core.pairing.PairingFailure
import com.ohmytv.core.pairing.PairingResult
import com.ohmytv.core.pairing.PairingTokenStore
import com.ohmytv.core.playback.PlaybackOrchestratorPort
import com.ohmytv.core.playback.PlaybackRunner
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.search.SearchOutcome
import com.ohmytv.core.session.DeviceConnectionRegistry
import com.ohmytv.core.settings.LlmConfigTester
import com.ohmytv.core.settings.LlmSettings
import com.ohmytv.core.settings.OpenAiCompatibleConfigTester
import com.ohmytv.core.settings.ProfileRepository
import com.ohmytv.core.settings.SettingsRepository
import com.ohmytv.core.status.AccessibilityEnabler
import com.ohmytv.core.status.RuntimeStatusProvider
import com.ohmytv.core.time.Clock
import com.ohmytv.core.vision.VisionClient
import com.ohmytv.protocol.ServerMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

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
    /** 配对成功：设备 ID 与长期凭据只在这条响应里下发，服务端只留凭据摘要。 */
    data class Success(
        val deviceId: String,
        val deviceName: String,
        val credential: String,
    ) : PairingOutcome

    data class Failure(
        val reason: PairingFailure,
        val message: String,
    ) : PairingOutcome
}

/**
 * 服务端主动断开设备连接的原因。
 *
 * 关闭码决定手机端的行为：设备被移除后必须重新扫码，被同设备新连接接管则不需要重连。
 */
enum class DeviceCloseReason(
    val message: String,
    val closeCode: Short,
) {
    /** 设备被电视端移除或超出上限被淘汰，凭据已失效。 */
    DEVICE_REMOVED("设备已被电视端移除，请重新扫码", 4401),

    /** 同一设备的新连接顶替了旧连接，旧连接直接关闭。 */
    SUPERSEDED("控制权已被同一设备的新连接接管", 1008),
}

/** 最近一次任务的展示状态，WebSocket 重连时推送给手机。 */
data class TaskStatusSnapshot(
    val state: String = "idle",
    val detail: String? = null,
    val ownerDeviceName: String? = null,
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
    /** 已配对设备存储；默认进程内实现，生产由 app 层注入 Keystore 加密存储。 */
    pairedDeviceStore: PairedDeviceStore = PairedDeviceStore.InMemory(),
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
    /** 默认应用选择；TV 全局一份，不进入配置档案。 */
    val defaultAppStore: DefaultAppStore = DefaultAppStore.InMemory(),
    /** 按插件 id 索引的确定性起播编排；没有编排能力的插件不在表里。 */
    val playbackOrchestratorsByPluginId: Map<String, PlaybackOrchestratorPort> = emptyMap(),
    /** 当前已安装插件的重新检测入口；每次读取状态和起任务都调用，卸载后立即生效。 */
    val installedAppPluginsProvider: (() -> List<ActiveAppPlugin>)? = null,
    /** 全部已注册插件定义，含未安装；供网页渲染全量目标应用图标，不暴露包名与端口。 */
    val allAppPluginsProvider: (() -> List<TvAppPlugin>)? = null,
    /** 宿主按插件 id 惰性构造搜索与编排，避免启动期为闲置插件建网关。 */
    val targetAppServicesProvider: TargetAppServicesProvider = NoOpTargetAppServicesProvider,
    /**
     * 服务级作用域：Agent 与播放任务挂在这里，不随连接销毁。
     *
     * 控制器生命周期覆盖整个进程，任务因此能在手机锁屏断线后继续跑。
     */
    val serviceScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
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

    private val targetAppResolver = TargetAppResolver()

    /** 没有显式列表时退化为单个主插件，兼容未注入检测结果的宿主。 */
    private val fallbackPlugins: List<ActiveAppPlugin>
        get() = activeAppPlugins.ifEmpty {
            listOfNotNull(
                activeAppPlugin?.let { ActiveAppPlugin(it, config.targetPackageName, targetAppVersion) },
            )
        }

    /** 当前检测到的已安装插件；每次读取都重新检测，卸载后立即生效。 */
    fun installedAppPlugins(): List<ActiveAppPlugin> =
        installedAppPluginsProvider?.invoke() ?: fallbackPlugins

    /** 已注册插件全集；未注入时退化为当前已安装插件，兼容旧宿主。 */
    fun allAppPlugins(): List<TvAppPlugin> =
        allAppPluginsProvider?.invoke() ?: installedAppPlugins().map { it.plugin }

    /** 可设为默认应用的插件：已安装且具备确定性起播编排。 */
    fun playableInstalledPlugins(): List<ActiveAppPlugin> =
        installedAppPlugins().filter { it.plugin.supportsDeterministicPlayback }

    /** 当前默认应用及其实际回退目标；选择值未安装或不可起播时仍保留在选择里。 */
    fun defaultAppResolution() = targetAppResolver.resolveDefault(
        playableInstalledPlugins(),
        defaultAppStore.load(),
    )

    /** 保存可起播的已安装插件为默认应用；其他插件拒绝，避免写入无法使用的选择。 */
    fun saveDefaultApp(pluginId: String) = pluginId.trim()
        .takeIf { id -> id.isNotEmpty() && playableInstalledPlugins().any { it.plugin.id == id } }
        ?.let { id ->
            defaultAppStore.save(id)
            defaultAppResolution()
        }

    /** 网页播放按当前目标应用取编排端口；没有编排能力的插件返回 null。 */
    fun orchestratorFor(pluginId: String?): PlaybackOrchestratorPort? {
        val targetId = pluginId ?: defaultAppResolution().targetPlugin?.plugin?.id
        if (targetId != null) {
            playbackOrchestratorsByPluginId[targetId]?.let { return it }
            targetAppServicesProvider.servicesFor(targetId).playbackOrchestrator?.let { return it }
            if (hasDynamicPluginAssembly()) {
                return null
            }
            return playbackOrchestratorPort.takeIf {
                installedAppPlugins().firstOrNull()?.plugin?.id == targetId
            }
        }
        // 没有插件上下文时保留旧宿主的固定编排；动态装配宿主不能复用已卸载插件的端口。
        return if (hasDynamicPluginAssembly()) null else playbackOrchestratorPort
    }

    /** 网页搜索按当前目标应用取网关；没有装配目标插件时沿用兼容注入。 */
    fun searchGatewayFor(pluginId: String?): SearchGateway? {
        val targetId = pluginId ?: defaultAppResolution().targetPlugin?.plugin?.id
        if (targetId != null) {
            targetAppServicesProvider.servicesFor(targetId).searchGateway?.let { return it }
            if (hasDynamicPluginAssembly()) {
                return null
            }
            return searchGateway.takeIf {
                installedAppPlugins().firstOrNull()?.plugin?.id == targetId
            }
        }
        return if (hasDynamicPluginAssembly()) null else searchGateway
    }

    private fun hasDynamicPluginAssembly(): Boolean =
        installedAppPluginsProvider != null ||
            targetAppServicesProvider !== NoOpTargetAppServicesProvider ||
            playbackOrchestratorsByPluginId.isNotEmpty()

    /** 按本次目标插件返回起播入口；显式指定无编排插件时返回 null。 */
    fun playbackRunnerFor(pluginId: String?): PlaybackRunner? {
        if (pluginId == null) {
            val targetId = defaultAppResolution().targetPlugin?.plugin?.id
            if (targetId != null) {
                return playbackRunnerFor(targetId)
            }
            return if (hasDynamicPluginAssembly()) null else playbackRunner
        }
        if (hasDynamicPluginAssembly()) {
            return orchestratorFor(pluginId)?.asRunner()
        }
        return playbackRunner
    }

    /** Agent 使用的高层起播入口。 */
    val playbackRunner: PlaybackRunner? = playbackRunner
        ?: playbackOrchestratorPort?.asRunner()

    private val pairingStore = PairingTokenStore(clock, config.pairingTtlMillis)
    /** 已配对设备的长期登记簿，同时承担原 SessionStore 的凭据校验职责。 */
    private val pairedDeviceRegistry = PairedDeviceRegistry(pairedDeviceStore, clock)
    /** 设备级连接表，取代原单控制会话闸门；多台设备可同时在线。 */
    private val deviceConnections = DeviceConnectionRegistry()
    /** connectionId 到「服务端主动断开」回调；设备被吊销时用来断开它的连接。 */
    private val connectionClosers = mutableMapOf<String, (DeviceCloseReason) -> Unit>()
    /** connectionId 到「把消息写回这台手机」的通道；任务结果靠它投递，不是任务作用域。 */
    private val connectionSenders = mutableMapOf<String, suspend (ServerMessage) -> Unit>()

    /**
     * 已配对设备列表读数，电视端设备列表（工单 05）直接订阅。
     *
     * 只在这里缓存一份，认证与配额都读它，避免每次 WebSocket 握手都解密整份存储。
     * 初值为空，读取存储会解密凭据摘要，因此不在构造期做（app 层不允许主线程碰 Keystore）。
     */
    private val _pairedDevices = MutableStateFlow<List<PairedDevice>>(emptyList())
    val pairedDevices: StateFlow<List<PairedDevice>> = _pairedDevices.asStateFlow()
    private val pairedDevicesLoaded = AtomicBoolean(false)

    private val pairingRateLimiter = IpRateLimiter(clock, maxRequests = 10, windowMillis = 60_000L)
    private val webSocketRateLimiter = IpRateLimiter(clock, maxRequests = 30, windowMillis = 60_000L)
    private val configRateLimiter = IpRateLimiter(clock, maxRequests = 30, windowMillis = 60_000L)
    // 未认证连接只是握手在途，配额跟已配对设备数联动，10 台冷启动不会溢出。
    private val unauthenticatedConnections = UnauthenticatedConnectionLimiter { pairedDevices.value.size + 2 }
    private val agentTurns = mutableMapOf<String, List<AgentTurn>>()
    /** 设备任务槽，键是设备 ID：任务挂设备而不是连接，断线不释放槽。 */
    private val deviceTasks = mutableMapOf<String, DeviceTaskSlot>()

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

    /**
     * 最近一次自动淘汰记录，电视主页的设备区域直接订阅。
     *
     * 只用于展示：不弹窗、不需交互，被下一条淘汰覆盖；手动移除不写这里。
     */
    private val _autoEvictionNotice = MutableStateFlow<AutoEvictionNotice?>(null)
    val autoEvictionNotice: StateFlow<AutoEvictionNotice?> = _autoEvictionNotice.asStateFlow()

    private val _events = MutableSharedFlow<TvAgentEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<TvAgentEvent> = _events.asSharedFlow()

    private val _taskStatus = MutableStateFlow(TaskStatusSnapshot())
    val taskStatus: StateFlow<TaskStatusSnapshot> = _taskStatus.asStateFlow()

    /**
     * 当前占用设备任务槽的任务；电视主页据此决定本地取消入口是否出现。
     *
     * 不用 [TaskStatusSnapshot.state] 推导：那是展示状态，任务结束后仍停在 done/error，
     * 槽是否被占用才是「现在能不能停」的唯一事实。
     */
    private val _activeDeviceTask = MutableStateFlow<DeviceTaskOwner?>(null)
    val activeDeviceTask: StateFlow<DeviceTaskOwner?> = _activeDeviceTask.asStateFlow()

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

    /**
     * 记录最近任务状态；重连时由 WebSocket 处理器推送给手机。
     *
     * [ownerDeviceId] 是发起任务的设备：非空时把设备名一并带进状态，
     * 让其他设备知道该等谁。
     */
    fun updateTaskStatus(state: String, detail: String? = null, ownerDeviceId: String? = null) {
        _taskStatus.value = TaskStatusSnapshot(
            state = state,
            detail = detail,
            ownerDeviceName = ownerDeviceId?.let { deviceName(it) },
            updatedAtMillis = clock.nowMillis(),
        )
    }


    /** 读取设备最近六轮 Agent 对话；键是设备 ID，多设备各自独立。 */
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

    /**
     * 占用设备任务槽；已被占用时返回 null，调用方据此给出 DEVICE_BUSY。
     *
     * 槽是整台电视的单任务位：第二台设备下任务时槽已被第一台设备占用，
     * 因此并发设备之间靠它串行，而不是各自跑一个任务。
     */
    fun acquireDeviceTask(deviceId: String, kind: DeviceTaskKind): DeviceTaskSlot? {
        val slot = synchronized(deviceTasks) {
            if (deviceTasks.isNotEmpty()) {
                return null
            }
            DeviceTaskSlot(deviceId, kind).also { deviceTasks[deviceId] = it }
        }
        // 设备名要在锁外解析：首次调用会解密整份存储。
        _activeDeviceTask.value = DeviceTaskOwner(kind = kind, deviceName = deviceName(deviceId))
        return slot
    }

    /** 任务结束时释放槽；只有仍属于该任务时才移除，避免误删后来者的槽。 */
    fun releaseDeviceTask(slot: DeviceTaskSlot) {
        val released = synchronized(deviceTasks) {
            if (deviceTasks[slot.deviceId] === slot) {
                deviceTasks.remove(slot.deviceId)
                true
            } else {
                false
            }
        }
        if (released) {
            _activeDeviceTask.value = null
        }
    }

    fun activeDeviceTask(deviceId: String): DeviceTaskKind? =
        synchronized(deviceTasks) { deviceTasks[deviceId]?.kind }

    /** 取消当前设备任务；[canceller] 是取消者设备名（电视本地为 null），写入审计。 */
    fun cancelActiveDeviceTask(canceller: String?): DeviceTaskKind? {
        val slot = synchronized(deviceTasks) { deviceTasks.values.firstOrNull() } ?: return null
        slot.requestCancel()
        logTaskCancelled(slot.kind, canceller)
        return slot.kind
    }

    /** 设备忙碌提示：带上占用设备名，第二台手机才知道该等谁。 */
    fun deviceBusyMessage(): String {
        val owner = activeDeviceTaskOwner()?.deviceName
        return owner?.let { "电视正在执行「$it」的任务，请稍后再试" }
            ?: "电视正在执行其他任务，请稍后再试"
    }

    /** 签发新的配对令牌，并更新二维码所需的明文令牌。令牌轮换不改变连接状态。 */
    fun issuePairingToken(): IssuedPairingToken {
        val issued = pairingStore.issue()
        publishPairingToken(issued)
        return issued
    }

    /**
     * 预检配对令牌：只校验是否仍可用，不消费令牌。
     *
     * 配对页在提交设备名前用它判断二维码是否还有效；返回 null 表示可以继续兑换。
     */
    fun inspectPairingToken(rawToken: String): PairingOutcome.Failure? =
        when (val result = pairingStore.inspect(rawToken)) {
            is PairingResult.Success -> null
            is PairingResult.Failure ->
                PairingOutcome.Failure(result.reason, pairingFailureMessage(result.reason))
        }

    /**
     * 兑换配对令牌并登记设备。
     *
     * 令牌仍是一次性：兑换成功后立即轮换二维码令牌。设备拿到的是长期凭据，
     * 明文只在这条响应里下发一次，服务端只保存摘要。
     */
    fun redeemPairing(rawToken: String, clientIp: String, deviceName: String): PairingOutcome {
        return when (val result = pairingStore.redeem(rawToken, clientIp)) {
            is PairingResult.Success -> {
                val credential = DeviceCredential.issue()
                val registration = pairedDeviceRegistry.register(
                    id = UUID.randomUUID().toString(),
                    name = deviceName,
                    credentialHash = DeviceCredential.hash(credential),
                )
                // 已使用的二维码立即换成新令牌，避免电视长时间展示失效二维码。
                publishPairingToken(pairingStore.issue())
                refreshPairedDevices()
                // 满额时最久未连接的设备已被挤出登记簿，这里补上断连与审计。
                registration.evicted?.let { evicted ->
                    retireDevice(evicted, "设备数量超出上限")
                    // 电视上要看到「已自动移除最久未连接的『X』」，只展示不交互。
                    _autoEvictionNotice.value = AutoEvictionNotice(
                        deviceName = SensitiveTextRedactor.redact(evicted.name).orEmpty(),
                        evictedAtMillis = clock.nowMillis(),
                    )
                }
                logDeviceAudit(AuditEventType.DEVICE_PAIRED, registration.device, "来自 $clientIp")
                // 已有手机在控制时，新设备的配对不能把界面状态改回“等待连接”。
                if (_connection.value != TvConnectionState.CONNECTED) {
                    _connection.value = TvConnectionState.PAIRED
                }
                _events.tryEmit(TvAgentEvent.PairingSucceeded(clientIp))
                PairingOutcome.Success(
                    deviceId = registration.device.id,
                    deviceName = registration.device.name,
                    credential = credential,
                )
            }

            is PairingResult.Failure -> {
                val message = pairingFailureMessage(result.reason)
                _events.tryEmit(TvAgentEvent.PairingRejected(message))
                PairingOutcome.Failure(reason = result.reason, message = message)
            }
        }
    }

    /** 用长期凭据认证设备，并把该设备提升为最近使用；WebSocket 握手走这里。 */
    fun authenticateDevice(rawCredential: String): PairedDevice? =
        pairedDeviceRegistry.authenticate(rawCredential)?.also { refreshPairedDevices() }

    /** 只读校验长期凭据；HTTP 接口每次请求都会走这里，不回写连接序号。 */
    fun validateDeviceCredential(rawCredential: String): PairedDevice? =
        pairedDeviceRegistry.find(rawCredential)

    /**
     * 登记一条已认证的设备连接。
     *
     * 同一设备的新连接顶替旧连接（返回被顶替的 connectionId），不同设备互不影响；
     * [closeConnection] 用于服务端主动断开，参数是给手机的关闭原因；
     * [send] 是把消息写回这台手机的通道，任务结果靠它投递而不是靠连接存活。
     */
    fun beginDeviceConnection(
        deviceId: String,
        connectionId: String,
        closeConnection: (DeviceCloseReason) -> Unit,
        send: suspend (ServerMessage) -> Unit,
    ): String? {
        val replaced = deviceConnections.connect(deviceId, connectionId)
        val replacedCloser = synchronized(connectionClosers) {
            val previous = replaced?.let { connectionClosers.remove(it) }
            connectionClosers[connectionId] = closeConnection
            previous
        }
        synchronized(connectionSenders) {
            replaced?.let { connectionSenders.remove(it) }
            connectionSenders[connectionId] = send
        }
        // 立即关掉被顶替的旧连接：手机切网时旧连接通常已成半开状态，
        // 只靠旧连接自己发现失权会让它一直挂着。
        replacedCloser?.invoke(DeviceCloseReason.SUPERSEDED)
        return replaced
    }

    /** 把消息发给设备当前连接；设备离线时静默丢弃，任务继续跑。 */
    suspend fun sendToDevice(deviceId: String, message: ServerMessage) {
        val connectionId = deviceConnections.connectionOf(deviceId) ?: return
        sendToConnection(connectionId, message)
    }

    /**
     * 把消息发给指定连接；连接已不在登记表里时返回 false。
     *
     * 危险动作确认只走这条通道：请求必须落回发起任务的那条连接，
     * 同一设备重连后的新连接收不到也批不了，因此连接不在就当作请求失效。
     */
    suspend fun sendToConnection(connectionId: String, message: ServerMessage): Boolean {
        val sender = synchronized(connectionSenders) { connectionSenders[connectionId] } ?: return false
        return runCatching { sender(message) }.isSuccess
    }

    /** 当前连接是否仍是其设备的当前连接；被同设备新连接接管后返回 false。 */
    fun isControlOwner(connectionId: String): Boolean =
        deviceConnections.isActiveConnection(connectionId)

    /** 连接结束时摘下登记，只有设备的当前连接会被移除。 */
    fun endDeviceConnection(connectionId: String) {
        deviceConnections.disconnect(connectionId)
        synchronized(connectionClosers) { connectionClosers.remove(connectionId) }
        synchronized(connectionSenders) { connectionSenders.remove(connectionId) }
    }

    /** 吊销一台已配对设备：先取消它的任务，再断开连接；手动移除与自动淘汰共用。 */
    fun revokeDevice(deviceId: String): Boolean {
        val removed = pairedDeviceRegistry.remove(deviceId) ?: return false
        refreshPairedDevices()
        retireDevice(removed, "电视端主动移除")
        return true
    }

    /**
     * 吊销路径共用：设备被移除后它的连接会断，任务必须先在还能收尾时停下，
     * 否则会出现没人能取消的孤儿任务。
     */
    private fun retireDevice(device: PairedDevice, reason: String) {
        val cancelled = cancelDeviceTask(device.id)
        disconnectDevice(device.id, DeviceCloseReason.DEVICE_REMOVED)
        val detail = if (cancelled != null) "$reason，已取消进行中的任务" else reason
        logDeviceAudit(AuditEventType.DEVICE_REMOVED, device, detail)
    }

    /** 连接所属的设备；用于把 DEVICE_BUSY 文案与审计归到具体设备。 */
    fun deviceForConnection(connectionId: String): PairedDevice? {
        val deviceId = deviceConnections.deviceOf(connectionId) ?: return null
        ensurePairedDevicesLoaded()
        return pairedDevices.value.firstOrNull { it.id == deviceId }
    }

    /** 当前占用设备任务槽的设备与设备名；没有任务时返回 null。 */
    fun activeDeviceTaskOwner(): DeviceTaskOwner? = _activeDeviceTask.value

    fun onConnectionOpened() {
        _connection.value = TvConnectionState.CONNECTED
    }

    fun onConnectionClosed(reason: String) {
        // 多台设备可以同时在线：最后一台连接断开时才回到未连接。
        // 被同设备新连接接管的旧连接不留在登记表里，因此它的关闭不会误判为断开。
        if (!deviceConnections.isOnline() && _connection.value == TvConnectionState.CONNECTED) {
            _connection.value = TvConnectionState.DISCONNECTED
        }
        _events.tryEmit(TvAgentEvent.SessionClosed(reason))
    }

    /** 重新读取已配对设备列表；读取会解密凭据摘要，调用方应放在 IO 线程。 */
    fun refreshPairedDevices() {
        pairedDevicesLoaded.set(true)
        _pairedDevices.value = pairedDeviceRegistry.list()
    }

    /** 未认证配额要用到设备数：首次用时在 WebSocket 工作线程里补一次读取。 */
    private fun ensurePairedDevicesLoaded() {
        if (pairedDevicesLoaded.compareAndSet(false, true)) {
            _pairedDevices.value = pairedDeviceRegistry.list()
        }
    }

    /** 断开设备当前连接；设备记录已不在登记簿里的淘汰路径也走这里。 */
    private fun disconnectDevice(deviceId: String, reason: DeviceCloseReason) {
        deviceConnections.remove(deviceId)?.let { connectionId ->
            val close = synchronized(connectionClosers) { connectionClosers.remove(connectionId) }
            close?.invoke(reason)
        }
    }

    /** 取消指定设备正在跑的任务；设备没有任务时返回 null。 */
    private fun cancelDeviceTask(deviceId: String): DeviceTaskKind? {
        val slot = synchronized(deviceTasks) { deviceTasks[deviceId] } ?: return null
        slot.requestCancel()
        return slot.kind
    }

    /** 设备名进入协议与审计前统一脱敏。 */
    private fun deviceName(deviceId: String): String? {
        ensurePairedDevicesLoaded()
        return pairedDevices.value.firstOrNull { it.id == deviceId }
            ?.name
            ?.let { SensitiveTextRedactor.redact(it) }
    }

    private fun logTaskCancelled(kind: DeviceTaskKind, canceller: String?) {
        val detail = canceller?.let { "由设备「${SensitiveTextRedactor.redact(it)}」取消" }
            ?: "电视本地取消"
        auditLogger.log(
            AuditEvent(
                timestampMs = clock.nowMillis(),
                path = AuditPath.SYSTEM,
                type = AuditEventType.TASK_CANCELLED,
                tool = if (kind == DeviceTaskKind.AGENT) "agent" else "playback",
                detail = detail,
            ),
        )
    }

    private fun logDeviceAudit(type: AuditEventType, device: PairedDevice, detail: String) {
        auditLogger.log(
            AuditEvent(
                timestampMs = clock.nowMillis(),
                path = AuditPath.SYSTEM,
                type = type,
                tool = "pairing",
                detail = "设备「${device.name}」$detail",
            ),
        )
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

    /** 未认证连接配额：已配对设备数 + 2。 */
    fun unauthenticatedConnectionCapacity(): Int {
        ensurePairedDevicesLoaded()
        return pairedDevices.value.size + 2
    }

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

/** 编排端口包装为 Agent 起播入口；显式指定无编排插件时不生成入口。 */
private fun PlaybackOrchestratorPort.asRunner(): PlaybackRunner = PlaybackRunner { request, isActive ->
    play(request, null, isActive)
}
