package com.ohmytv.agent

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import com.ohmytv.agent.accessibility.AccessibilityDeviceGateway
import com.ohmytv.agent.accessibility.AndroidSecureSettings
import com.ohmytv.agent.accessibility.DirectSecureSettingsEnabler
import com.ohmytv.agent.accessibility.ManualGuidanceEnabler
import com.ohmytv.agent.accessibility.ServiceAccessibilitySession
import com.ohmytv.agent.accessibility.ShizukuAccessibilityEnabler
import com.ohmytv.agent.accessibility.TvAccessibilityService
import com.ohmytv.agent.audio.AndroidVolumeController
import com.ohmytv.agent.audit.FileAuditLogger
import com.ohmytv.agent.confirmation.AndroidTvConfirmationUi
import com.ohmytv.agent.confirmation.TvConfirmationGate
import com.ohmytv.agent.settings.ASR_KEY_ALIAS
import com.ohmytv.agent.settings.AndroidAppPackageProvider
import com.ohmytv.agent.settings.AndroidInstalledAppsProvider
import com.ohmytv.agent.settings.AndroidKeystoreSettingsCipher
import com.ohmytv.agent.settings.EncryptedPairedDeviceStore
import com.ohmytv.agent.settings.EncryptedProfileRepository
import com.ohmytv.agent.settings.SharedPreferencesAsrStore
import com.ohmytv.agent.settings.SharedPreferencesDefaultAppStore
import com.ohmytv.agent.settings.SharedPreferencesProfileStore
import com.ohmytv.agent.shizuku.AndroidVolumeReader
import com.ohmytv.agent.shizuku.BitmapBlackScreenDetector
import com.ohmytv.agent.shizuku.ShizukuShellRunner
import com.ohmytv.agent.shizuku.ShizukuStatusMonitor
import com.ohmytv.core.apps.ActiveAppPlugin
import com.ohmytv.core.apps.AppPluginRegistry
import com.ohmytv.core.apps.DefaultAppStore
import com.ohmytv.core.apps.TargetAppResolver
import com.ohmytv.core.apps.ktcp.KtcpPlugin
import com.ohmytv.core.apps.mgtv.MgtvPlugin
import com.ohmytv.core.apps.qigua.QiguaPlugin
import com.ohmytv.core.apps.tvbox.TvBoxPlugin
import com.ohmytv.core.apps.xiaodianshi.XiaoDianShiPlugin
import com.ohmytv.core.apps.tvbox.search.DefaultSearchBaseUrlProvider
import com.ohmytv.core.apps.tvbox.search.RemoteThenUiSearchGateway
import com.ohmytv.core.apps.tvbox.search.SearchUiFallback
import com.ohmytv.core.asr.AsrSettingsRepository
import com.ohmytv.core.asr.DefaultAsrSettingsRepository
import com.ohmytv.core.asr.HttpURLConnectionAsrTransport
import com.ohmytv.core.asr.TencentAsrClient
import com.ohmytv.core.audit.AuditLogger
import com.ohmytv.core.cache.DefaultTaskCache
import com.ohmytv.core.cache.FileTaskCacheStore
import com.ohmytv.core.cache.TaskCache
import com.ohmytv.core.pairing.PairedDeviceStore
import com.ohmytv.core.cache.TaskCacheMatcher
import com.ohmytv.core.device.CompositeDeviceGateway
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.ScreenSize
import com.ohmytv.core.device.SensitiveFieldPatterns
import com.ohmytv.core.device.SensitiveFieldRegistry
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.device.ShizukuDeviceGateway
import com.ohmytv.core.device.ShizukuState
import com.ohmytv.core.llm.OpenAiCompatibleLlmClient
import com.ohmytv.core.net.LanIpProvider
import com.ohmytv.core.net.NetworkAddress
import com.ohmytv.core.playback.PlaybackDependencies
import com.ohmytv.core.playback.PlaybackOrchestratorPort
import com.ohmytv.core.search.HttpUrlConnectionSearchTransport
import com.ohmytv.core.settings.LlmProfileSummary
import com.ohmytv.core.settings.LlmSettings
import com.ohmytv.core.settings.LlmTestResult
import com.ohmytv.core.settings.ProfileBackedSettingsRepository
import com.ohmytv.core.settings.ProfileRepository
import com.ohmytv.core.settings.SettingsRepository
import com.ohmytv.core.status.AccessibilityEnabler
import com.ohmytv.core.status.SelectingAccessibilityEnabler
import com.ohmytv.core.status.KeepAliveStrategy
import com.ohmytv.core.status.RuntimeStatus
import com.ohmytv.core.status.RuntimeStatusProvider
import com.ohmytv.core.vision.VisionClient
import com.ohmytv.server.support.RealClock
import com.ohmytv.server.TvAgentConfig
import com.ohmytv.server.TvAgentController
import com.ohmytv.server.TvAgentServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.io.File

/**
 * 应用进程内的服务器与设备通道单例。
 *
 * [initialize] 必须先于 [controller] 访问；Activity 与 Service 都调用它是幂等的。
 * 使用 generation 计数避免服务重建时旧的异步 stop 误停新服务器。
 */
object TvAgentRuntime {
    /** 可选手机网页壳的包名；它以画中画/浮层运行，不能当作目标应用界面。 */
    private const val PHONE_APP_PACKAGE_NAME: String = "com.ohmytv.phone"

    private const val CACHE_FILE_NAME: String = "task-cache.json"

    private val lock = Any()
    private val runtimeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var configRef: TvAgentConfig? = null

    @Volatile
    private var controllerRef: TvAgentController? = null

    @Volatile
    private var monitorRef: ShizukuStatusMonitor? = null

    @Volatile
    private var settingsRepositoryRef: SettingsRepository? = null

    @Volatile
    private var profileRepositoryRef: ProfileRepository? = null

    /** 初始化时检测到的激活插件；状态层直接复用，避免每次快照重复查询。 */
    @Volatile
    private var activePluginRef: ActiveAppPlugin? = null

    @Volatile
    private var statusProviderRef: RuntimeStatusProvider? = null

    /** 可选视觉模型；默认不配置，注入后 Agent 才会调用视觉回退。 */
    @Volatile
    private var visionClientRef: VisionClient? = null

    private var server: TvAgentServer? = null
    private var generation = 0L

    /** 当前配置；初始化时会用检测到的影视仓包名替换默认值。 */
    val config: TvAgentConfig
        get() = configRef ?: TvAgentConfig()

    /** 局域网 IP 提供者，供二维码与自检共用。 */
    val lanIpProvider: LanIpProvider = object : LanIpProvider {
        override fun currentIpv4(): String? = NetworkAddress.findLanIpv4()
    }

    /** 默认保活策略；画中画进入/退出由 MainActivity 按 PipFullscreenPolicy 执行。 */
    private val keepAliveStrategy: KeepAliveStrategy = PipKeepAliveStrategy

    val controller: TvAgentController
        get() = controllerRef ?: error("TvAgentRuntime 尚未初始化")

    internal val settingsRepository: SettingsRepository
        get() = settingsRepositoryRef ?: error("TvAgentRuntime 尚未初始化")

    /** Shizuku 状态流；初始化后可用。 */
    val shizukuState: StateFlow<ShizukuState>?
        get() = monitorRef?.state

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        synchronized(lock) {
            if (controllerRef != null) {
                return
            }
            // 存储层是多份档案；旧单份配置键在仓库构造时清理，不做迁移。
            // 档案与语音识别配置共用同一个 SharedPreferences 文件，键名互相独立。
            val prefs = appContext.getSharedPreferences(
                EncryptedProfileRepository.PREFS_NAME,
                Context.MODE_PRIVATE,
            )
            val profiles = buildProfileRepository(prefs)
            profileRepositoryRef = profiles
            // 现有设置页和配置接口继续读写当前生效档案。
            val repository = ProfileBackedSettingsRepository(profiles)
            settingsRepositoryRef = repository
            // 语音识别是单份配置，用独立 Keystore 别名加密，重置时不影响 LLM 档案。
            val asrRepository = DefaultAsrSettingsRepository(
                store = SharedPreferencesAsrStore(prefs),
                cipher = AndroidKeystoreSettingsCipher(ASR_KEY_ALIAS),
            )
            // 默认应用是 TV 全局一份的本地偏好，与生效档案和语音识别配置互不干扰。
            val defaultAppStore: DefaultAppStore = SharedPreferencesDefaultAppStore(prefs)
            // 插件注册表是目标应用身份检测的唯一入口：命中即激活，未命中显式降级为无目标应用。
            val target = buildTargetConfig(appContext, defaultAppStore)
            val currentConfig = target.config
            configRef = currentConfig
            // 字段级脱敏模式由激活插件贡献，进程内只需安装一次。
            SensitiveTextRedactor.installFieldRegistry(
                SensitiveFieldRegistry.of(
                    target.activePlugin?.plugin?.sensitiveFields
                        ?: SensitiveFieldPatterns.EMPTY,
                ),
            )

            val monitor = ShizukuStatusMonitor(appContext)
            monitor.start()
            val gateways = buildDeviceGateways(appContext, currentConfig, monitor)
            val playback = buildSearchAndPlayback(
                currentConfig,
                gateways.composite,
                target.activePlugin,
                target.activePlugins,
            )
            val statusProvider = buildStatusProvider(repository, monitor, keepAliveStrategy)
            statusProviderRef = statusProvider
            val auditLogger = FileAuditLogger(
                File(appContext.filesDir, "audit/audit.jsonl"),
            )
            controllerRef = buildController(
                appContext = appContext,
                config = currentConfig,
                pairedDeviceStore = EncryptedPairedDeviceStore(prefs),
                profiles = profiles,
                settingsRepository = repository,
                asrSettingsRepository = asrRepository,
                deviceGateway = gateways.composite,
                searchGateway = playback.searchGateway,
                playbackOrchestrator = playback.orchestrator,
                statusProvider = statusProvider,
                accessibilityEnabler = gateways.accessibilityEnabler,
                taskCache = buildTaskCache(appContext, currentConfig),
                auditLogger = auditLogger,
                activePlugin = target.activePlugin,
                activePlugins = target.activePlugins,
                defaultAppStore = defaultAppStore,
                playbackOrchestrators = playback.orchestrators,
            )
            monitorRef = monitor
            // 已配对设备列表要解密凭据摘要，放到启动协程里读，主线程不接触 Keystore。
            runtimeScope.launch {
                runCatching { controllerRef?.refreshPairedDevices() }
            }
            // 读取生效档案并异步启用 Agent；主线程不接触 Keystore。
            runtimeScope.launch {
                val client = runCatching { buildLlmClient(profiles) }.getOrNull()
                if (client != null) {
                    controllerRef?.updateLlmClient(client)
                }
            }
            // Shizuku 就绪后缓存屏幕尺寸，服务端坐标校验和滑动都依赖它。
            runtimeScope.launch {
                monitor.state.collect { state ->
                    if (state.isReady()) {
                        runCatching { gateways.shizuku.refreshScreenSize() }
                    }
                }
            }
        }
    }

    /** 必须在 MainActivity 前台调用，授权界面不能在后台启动。 */
    fun requestShizukuPermission(): Boolean = monitorRef?.requestPermission() ?: false

    /** 保存 LLM 配置并立即重建 Agent 客户端；调用方应放在 IO 线程。 */
    internal fun saveLlmSettings(settings: LlmSettings) {
        settingsRepository.saveLlmSettings(settings)
        // 以仓库中的生效档案为准，确保留空 Key 时沿用已保存的 Key。
        controller.applyLlmSettings(settingsRepository.loadLlmSettings())
    }

    internal fun currentLlmSettings(): LlmSettings? = settingsRepositoryRef?.loadLlmSettings()

    /** 当前生效档案摘要；调用方应放在 IO 线程，读取会解密全部 Key。 */
    internal fun currentActiveProfileSummary(): LlmProfileSummary? =
        profileRepositoryRef?.listSummaries()?.firstOrNull { it.active }

    /** 设置页的运行时自检快照；调用方应放在 IO 线程。 */
    internal fun runtimeStatus(): RuntimeStatus = statusProviderRef?.snapshot() ?: RuntimeStatus()

    /** 设置页“测试连接”入口。 */
    internal suspend fun testLlmSettings(settings: LlmSettings): LlmTestResult =
        controller.llmConfigTester.test(settings)

    /** 可选注入视觉模型；传 null 表示关闭视觉回退。 */
    fun setVisionClient(client: VisionClient?) {
        visionClientRef = client
        controllerRef?.updateVisionClient(client)
    }

    /** 存储层是多份加密档案；旧单份配置键在仓库构造时清理，不做迁移。 */
    private fun buildProfileRepository(prefs: SharedPreferences): ProfileRepository =
        EncryptedProfileRepository(
            store = SharedPreferencesProfileStore(prefs),
            cipher = AndroidKeystoreSettingsCipher(),
        )

    /**
     * 目标应用身份检测与配置构造。
     *
     * 包名检测只做 PackageManager 查询；版本号直接取检测结果，不再重复查询。
     */
    private fun buildTargetConfig(
        appContext: Context,
        defaultAppStore: DefaultAppStore,
    ): TargetConfig {
        val pluginRegistry = AppPluginRegistry(
            listOf(TvBoxPlugin(), XiaoDianShiPlugin(), KtcpPlugin(), QiguaPlugin(), MgtvPlugin()),
        )
        val installedPlugins = runCatching {
            pluginRegistry.detectInstalled(AndroidAppPackageProvider(appContext.packageManager))
        }.getOrDefault(emptyList())
        val resolution = TargetAppResolver().resolveDefault(
            installedPlugins,
            defaultAppStore.load(),
        )
        // 首次由注册顺位决定，之后沿用用户选择；未安装的选择保留在偏好中，只回退运行目标。
        if (defaultAppStore.load() == null && resolution.targetPlugin != null) {
            resolution.defaultAppId?.let(defaultAppStore::save)
        }
        val activePlugin = resolution.targetPlugin
        activePluginRef = activePlugin
        return TargetConfig(
            config = TvAgentConfig(
                targetPackageName = activePlugin?.packageName.orEmpty(),
                remoteSearchPort = activePlugin?.plugin?.searchPort ?: 0,
                protectedPackageName = appContext.packageName,
            ),
            activePlugin = activePlugin,
            activePlugins = installedPlugins,
        )
    }

    /** 组合 Shizuku 与无障碍通道，并构造无障碍授权器。 */
    private fun buildDeviceGateways(
        appContext: Context,
        config: TvAgentConfig,
        monitor: ShizukuStatusMonitor,
    ): DeviceGateways {
        val shizukuShell = ShizukuShellRunner()
        val volumeReader = AndroidVolumeReader(appContext)
        val blackScreenDetector = BitmapBlackScreenDetector()
        val shizukuGateway = ShizukuDeviceGateway(
            stateProvider = { monitor.state.value },
            shell = shizukuShell,
            screenSizeProvider = { displaySize(appContext) },
            targetPackage = config.targetPackageName,
            protectedPackagesProvider = {
                setOfNotNull(config.protectedPackageName, PHONE_APP_PACKAGE_NAME)
            },
            volumeReader = { volumeReader.read() },
            blackScreenDetector = { bytes -> blackScreenDetector.isBlack(bytes) },
        )
        val accessibilityGateway = AccessibilityDeviceGateway(
            sessionProvider = {
                TvAccessibilityService.current()?.let(::ServiceAccessibilitySession)
            },
            config = config,
        )
        val componentName = ComponentName(
            appContext.packageName,
            TvAccessibilityService::class.java.name,
        ).flattenToString()
        val secureSettings = AndroidSecureSettings(appContext)
        // 三种启用方式都构造出来，每次点击「一键开启」都按当前 canWrite 与 Shizuku 状态重新选择执行者。
        val accessibilityEnabler = SelectingAccessibilityEnabler(
            canWriteProvider = secureSettings::canWrite,
            shizukuStateProvider = { monitor.state.value },
            direct = DirectSecureSettingsEnabler(
                componentName = componentName,
                secureSettings = secureSettings,
                serviceConnectedProvider = { TvAccessibilityService.current() != null },
            ),
            shizuku = ShizukuAccessibilityEnabler(
                componentName = componentName,
                shellRunner = shizukuShell,
                serviceConnectedProvider = { TvAccessibilityService.current() != null },
            ),
            manual = ManualGuidanceEnabler(componentName = componentName),
        )
        val composite = CompositeDeviceGateway(
            shizuku = shizukuGateway,
            accessibility = accessibilityGateway,
            shizukuStateProvider = { monitor.state.value },
            protectedPackagesProvider = {
                setOfNotNull(config.protectedPackageName, PHONE_APP_PACKAGE_NAME)
            },
            volumeController = AndroidVolumeController(appContext),
        )
        return DeviceGateways(
            composite = composite,
            shizuku = shizukuGateway,
            accessibilityEnabler = accessibilityEnabler,
        )
    }

    /** 搜索与确定性起播编排；两者共用同一复合设备通道。 */
    private fun buildSearchAndPlayback(
        config: TvAgentConfig,
        device: DeviceGateway,
        activePlugin: ActiveAppPlugin?,
        installedPlugins: List<ActiveAppPlugin>,
    ): SearchAndPlayback {
        val searchGateway = buildSearchGateway(config, device, config.targetPackageName)
        // 每个插件用自己的包名与搜索端口构造编排；没有编排能力的插件不进入映射。
        val orchestrators = installedPlugins.mapNotNull { installed ->
            val pluginConfig = config.copy(
                targetPackageName = installed.packageName,
                remoteSearchPort = installed.plugin.searchPort ?: 0,
            )
            val gateway = if (installed == activePlugin) {
                searchGateway
            } else {
                buildSearchGateway(pluginConfig, device, installed.packageName)
            }
            val dependencies = PlaybackDependencies(
                device = device,
                searchGateway = gateway,
                clock = RealClock(),
                targetPackageName = installed.packageName,
            )
            installed.plugin.playbackOrchestratorPort(dependencies)
                ?.let { installed.plugin.id to it }
        }.toMap()
        return SearchAndPlayback(
            searchGateway = searchGateway,
            // 未检测到目标应用或该插件无编排能力时保持 null，网页给出明确错误。
            orchestrator = activePlugin?.plugin?.id?.let(orchestrators::get),
            orchestrators = orchestrators,
        )
    }

    private fun buildSearchGateway(
        config: TvAgentConfig,
        device: DeviceGateway,
        targetPackageName: String,
    ): RemoteThenUiSearchGateway = RemoteThenUiSearchGateway(
        transport = HttpUrlConnectionSearchTransport(),
        baseUrlProvider = DefaultSearchBaseUrlProvider(config.remoteSearchPort) {
            NetworkAddress.findLanIpv4()
        },
        // 搜索观测与 UI 回退都走复合通道；观测优先无障碍，动作仍由 Shizuku 承担。
        deviceGateway = device,
        uiSearch = SearchUiFallback(device, targetPackageName),
    )

    /** 状态快照提供者；复用初始化时的检测结果，避免每次快照重复查询包管理器。 */
    private fun buildStatusProvider(
        settingsRepository: SettingsRepository,
        monitor: ShizukuStatusMonitor,
        keepAliveStrategy: KeepAliveStrategy,
    ): RuntimeStatusProvider = AndroidRuntimeStatusProvider(
        detectionProvider = { activePluginRef },
        accessibilityEnabledProvider = { TvAccessibilityService.current() != null },
        keepAliveStrategy = keepAliveStrategy,
        settingsRepository = settingsRepository,
        controllerProvider = { controllerRef },
        shizukuStateProvider = { monitor.state.value },
        lanIpProvider = lanIpProvider,
        serverRunningProvider = { isServerRunning() },
    )

    /** 成功路径缓存；关闭时返回 null，Agent 只走慢路径。 */
    private fun buildTaskCache(appContext: Context, config: TvAgentConfig): TaskCache? =
        if (config.cacheEnabled) {
            DefaultTaskCache(
                store = FileTaskCacheStore(File(appContext.filesDir, CACHE_FILE_NAME)),
                matcher = TaskCacheMatcher(),
                clock = RealClock(),
            )
        } else {
            null
        }

    /** 服务器状态中心；所有依赖以接口注入，运行时可替换。 */
    private fun buildController(
        appContext: Context,
        config: TvAgentConfig,
        pairedDeviceStore: PairedDeviceStore,
        profiles: ProfileRepository,
        settingsRepository: SettingsRepository,
        asrSettingsRepository: AsrSettingsRepository,
        deviceGateway: DeviceGateway,
        searchGateway: RemoteThenUiSearchGateway,
        playbackOrchestrator: PlaybackOrchestratorPort?,
        statusProvider: RuntimeStatusProvider,
        accessibilityEnabler: AccessibilityEnabler,
        taskCache: TaskCache?,
        auditLogger: AuditLogger,
        activePlugin: ActiveAppPlugin?,
        activePlugins: List<ActiveAppPlugin> = listOfNotNull(activePlugin),
        defaultAppStore: DefaultAppStore,
        playbackOrchestrators: Map<String, PlaybackOrchestratorPort> = emptyMap(),
    ): TvAgentController = TvAgentController(
        clock = RealClock(),
        config = config,
        pairedDeviceStore = pairedDeviceStore,
        deviceGateway = deviceGateway,
        llmClient = null,
        searchGateway = searchGateway,
        playbackOrchestratorPort = playbackOrchestrator,
        taskCache = taskCache,
        targetAppVersion = activePlugin?.versionName,
        settingsRepository = settingsRepository,
        asrSettingsRepository = asrSettingsRepository,
        // 每次识别前重新读取配置，网页端修改密钥后立即生效；签名与传输都在 core 内部完成。
        asrClient = TencentAsrClient(
            credentials = { asrSettingsRepository.loadAsrConfig() },
            transport = HttpURLConnectionAsrTransport(),
        ),
        profileRepository = profiles,
        statusProvider = statusProvider,
        accessibilityEnabler = accessibilityEnabler,
        phoneAppApkProvider = {
            runCatching { appContext.assets.open("phoneapp.apk") }.getOrNull()
        },
        localConfirmationGate = TvConfirmationGate(
            ui = AndroidTvConfirmationUi(appContext),
            timeoutMs = config.agentConfirmationTimeoutMillis,
        ),
        auditLogger = auditLogger,
        visionClient = visionClientRef,
        activeAppPlugin = activePlugin?.plugin,
        activeAppPlugins = activePlugins,
        defaultAppStore = defaultAppStore,
        playbackOrchestratorsByPluginId = playbackOrchestrators,
        installedApps = AndroidInstalledAppsProvider(
            context = appContext,
            excludedPackages = config.deniedLaunchPackages + listOfNotNull(config.protectedPackageName),
        ),
    )

    private fun buildLlmClient(profiles: ProfileRepository): OpenAiCompatibleLlmClient? {
        // 没有生效档案或档案不完整时保持 Agent 不可用。
        val settings = profiles.activeProfile()
            ?.toLlmSettings()
            ?.takeIf { it.isComplete() }
            ?: return null
        return runCatching {
            OpenAiCompatibleLlmClient(
                baseUrl = settings.baseUrl,
                apiKey = settings.apiKey,
                model = settings.model,
            )
        }.getOrNull()
    }

    fun refreshShizuku(): ShizukuState? = monitorRef?.refresh()

    fun startServer(): TvAgentServer {
        repeat(2) {
            val currentGeneration = synchronized(lock) {
                generation += 1
                generation
            }
            val started = TvAgentServer(controller, config)
            started.start()
            val accepted = synchronized(lock) {
                if (generation == currentGeneration) {
                    server = started
                    true
                } else {
                    false
                }
            }
            if (accepted) {
                return started
            }
            // 启动期间收到了 stop，丢弃本次启动的服务器并重试一次。
            started.stop()
        }
        throw IllegalStateException("服务启动被停止请求中断")
    }

    fun stopServer() {
        val toStop = synchronized(lock) {
            generation += 1
            server.also { server = null }
        }
        toStop?.stop()
    }

    /**
     * 只停止指定实例。服务重建时旧的异步 stop 不会误停新实例。
     */
    fun stopServer(expected: TvAgentServer) {
        val toStop = synchronized(lock) {
            if (server === expected) {
                generation += 1
                server = null
                expected
            } else {
                null
            }
        }
        toStop?.stop()
    }

    fun isServerRunning(): Boolean = synchronized(lock) { server != null }

    private fun displaySize(context: Context): ScreenSize {
        val metrics = context.resources.displayMetrics
        return ScreenSize(metrics.widthPixels, metrics.heightPixels)
    }

    /** 目标应用检测与配置构造结果。 */
    private data class TargetConfig(
        val config: TvAgentConfig,
        val activePlugin: ActiveAppPlugin?,
        val activePlugins: List<ActiveAppPlugin> = emptyList(),
    )

    /** 复合设备通道与配套的无障碍授权器。 */
    private data class DeviceGateways(
        val composite: CompositeDeviceGateway,
        val shizuku: ShizukuDeviceGateway,
        val accessibilityEnabler: AccessibilityEnabler,
    )

    /** 搜索网关与按插件索引的播放编排端口。 */
    private data class SearchAndPlayback(
        val searchGateway: RemoteThenUiSearchGateway,
        val orchestrator: PlaybackOrchestratorPort?,
        val orchestrators: Map<String, PlaybackOrchestratorPort> = emptyMap(),
    )
}
