package com.ohmytv.agent

import android.content.ComponentName
import android.content.Context
import com.ohmytv.agent.accessibility.AccessibilityDeviceGateway
import com.ohmytv.agent.accessibility.AndroidSecureSettings
import com.ohmytv.agent.accessibility.ServiceAccessibilitySession
import com.ohmytv.agent.accessibility.SettingsAccessibilityEnabler
import com.ohmytv.agent.accessibility.TvAccessibilityService
import com.ohmytv.agent.audit.FileAuditLogger
import com.ohmytv.agent.confirmation.AndroidTvConfirmationUi
import com.ohmytv.agent.confirmation.TvConfirmationGate
import com.ohmytv.agent.settings.AndroidAppPackageProvider
import com.ohmytv.agent.settings.AndroidKeystoreSettingsCipher
import com.ohmytv.agent.settings.EncryptedProfileRepository
import com.ohmytv.agent.settings.SharedPreferencesProfileStore
import com.ohmytv.agent.shizuku.AndroidVolumeReader
import com.ohmytv.agent.shizuku.BitmapBlackScreenDetector
import com.ohmytv.agent.shizuku.ShizukuShellRunner
import com.ohmytv.agent.shizuku.ShizukuStatusMonitor
import com.ohmytv.core.cache.DefaultTaskCache
import com.ohmytv.core.cache.FileTaskCacheStore
import com.ohmytv.core.cache.TaskCacheMatcher
import com.ohmytv.core.device.CompositeDeviceGateway
import com.ohmytv.core.device.ScreenSize
import com.ohmytv.core.device.ShizukuDeviceGateway
import com.ohmytv.core.device.ShizukuState
import com.ohmytv.core.llm.OpenAiCompatibleLlmClient
import com.ohmytv.core.net.LanIpProvider
import com.ohmytv.core.apps.AppPluginRegistry
import com.ohmytv.core.apps.tvbox.TvBoxPlugin
import com.ohmytv.core.apps.tvbox.playback.PlaybackOrchestrator
import com.ohmytv.core.apps.tvbox.search.DefaultSearchBaseUrlProvider
import com.ohmytv.core.search.HttpUrlConnectionSearchTransport
import com.ohmytv.core.apps.tvbox.search.RemoteThenUiSearchGateway
import com.ohmytv.core.apps.tvbox.search.SearchUiFallback
import com.ohmytv.core.settings.LlmProfileSummary
import com.ohmytv.core.settings.LlmSettings
import com.ohmytv.core.settings.LlmTestResult
import com.ohmytv.core.settings.ProfileBackedSettingsRepository
import com.ohmytv.core.settings.ProfileRepository
import com.ohmytv.core.settings.SettingsRepository
import com.ohmytv.core.settings.TargetAppDetector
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
    private const val MOCK_APP_PACKAGE: String = "com.ohmytv.mockapp"
    private const val CACHE_FILE_NAME: String = "task-cache.json"
    private val DEFAULT_TARGET_PACKAGE: String = TargetAppDetector.DEFAULT_CANDIDATES.first()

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

    @Volatile
    private var statusProviderRef: RuntimeStatusProvider? = null

    /** 可选视觉模型；默认不配置，注入后 Agent 才会调用视觉回退。 */
    @Volatile
    private var visionClientRef: VisionClient? = null

    private var server: TvAgentServer? = null
    private var generation = 0L

    /** 当前配置；初始化时会用检测到的影视仓包名替换默认值。 */
    val config: TvAgentConfig
        get() = configRef ?: TvAgentConfig(
            // 调试构建额外允许启动假影视仓，发布构建只允许真实目标应用。
            extraAllowedLaunchPackages = if (BuildConfig.DEBUG) {
                setOf(MOCK_APP_PACKAGE)
            } else {
                emptySet()
            },
        )

    /** 局域网 IP 提供者，供二维码与自检共用。 */
    val lanIpProvider: LanIpProvider = object : LanIpProvider {
        override fun currentIpv4(): String? = NetworkAddress.findLanIpv4()
    }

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
            val profiles = EncryptedProfileRepository(
                store = SharedPreferencesProfileStore(
                    appContext.getSharedPreferences(
                        EncryptedProfileRepository.PREFS_NAME,
                        Context.MODE_PRIVATE,
                    ),
                ),
                cipher = AndroidKeystoreSettingsCipher(),
            )
            profileRepositoryRef = profiles
            // 现有设置页和配置接口继续读写当前生效档案。
            val repository = ProfileBackedSettingsRepository(profiles)
            settingsRepositoryRef = repository
            // 运行时发现影视仓包名和版本；检测失败回退默认包，状态页会提示。
            // 插件注册表检测激活插件：命中即激活，未命中退化为纯通用 Agent。
            val pluginRegistry = AppPluginRegistry(listOf(TvBoxPlugin()))
            val activePlugin = runCatching {
                pluginRegistry.detectActive(AndroidAppPackageProvider(appContext.packageManager))
            }.getOrNull()
            val detection = runCatching {
                TargetAppDetector.detect(
                    AndroidAppPackageProvider(appContext.packageManager),
                )
            }.getOrNull()
            val targetPackageName = activePlugin?.packageName
                ?: detection
                    ?.takeIf { it.detected }
                    ?.packageName
                ?: DEFAULT_TARGET_PACKAGE
            // 包名检测只做 PackageManager 查询；Keystore 解密仍放到 IO，避免主线程 ANR。
            val currentConfig = TvAgentConfig(
                extraAllowedLaunchPackages = if (BuildConfig.DEBUG) {
                    setOf(MOCK_APP_PACKAGE)
                } else {
                    emptySet()
                },
                targetPackageName = targetPackageName,
                protectedPackageName = appContext.packageName,
            )
            configRef = currentConfig

            val monitor = ShizukuStatusMonitor(appContext)
            monitor.start()
            val volumeReader = AndroidVolumeReader(appContext)
            val blackScreenDetector = BitmapBlackScreenDetector()
            val shizukuShell = ShizukuShellRunner()
            val shizukuGateway = ShizukuDeviceGateway(
                stateProvider = { monitor.state.value },
                shell = shizukuShell,
                screenSizeProvider = { displaySize(appContext) },
                targetPackage = currentConfig.targetPackageName,
                protectedPackageProvider = { currentConfig.protectedPackageName },
                volumeReader = { volumeReader.read() },
                blackScreenDetector = { bytes -> blackScreenDetector.isBlack(bytes) },
            )
            val accessibilityGateway = AccessibilityDeviceGateway(
                sessionProvider = {
                    TvAccessibilityService.current()?.let(::ServiceAccessibilitySession)
                },
                config = currentConfig,
            )
            val accessibilityEnabler = SettingsAccessibilityEnabler(
                componentName = ComponentName(
                    appContext.packageName,
                    TvAccessibilityService::class.java.name,
                ).flattenToString(),
                secureSettings = AndroidSecureSettings(appContext),
                shellRunner = shizukuShell,
                shizukuStateProvider = { monitor.state.value },
                serviceConnectedProvider = { TvAccessibilityService.current() != null },
            )
            val composite = CompositeDeviceGateway(
                shizuku = shizukuGateway,
                accessibility = accessibilityGateway,
                shizukuStateProvider = { monitor.state.value },
                protectedPackageProvider = { currentConfig.protectedPackageName },
            )
            val searchGateway = RemoteThenUiSearchGateway(
                transport = HttpUrlConnectionSearchTransport(),
                baseUrlProvider = DefaultSearchBaseUrlProvider(currentConfig.remoteSearchPort) {
                    NetworkAddress.findLanIpv4()
                },
                // 搜索观测与 UI 回退都走复合通道；观测优先无障碍，动作仍由 Shizuku 承担。
                deviceGateway = composite,
                uiSearch = SearchUiFallback(composite, currentConfig.targetPackageName),
            )
            val playbackOrchestrator = PlaybackOrchestrator(
                device = composite,
                searchGateway = searchGateway,
                clock = RealClock(),
                targetPackageName = currentConfig.targetPackageName,
            )
            val statusProvider = AndroidRuntimeStatusProvider(
                context = appContext,
                settingsRepository = repository,
                controllerProvider = { controllerRef },
                shizukuStateProvider = { monitor.state.value },
                lanIpProvider = lanIpProvider,
                serverRunningProvider = { isServerRunning() },
            )
            statusProviderRef = statusProvider
            val auditLogger = FileAuditLogger(
                File(appContext.filesDir, "audit/audit.jsonl"),
            )
            val localConfirmationGate = TvConfirmationGate(
                ui = AndroidTvConfirmationUi(appContext),
                timeoutMs = config.agentConfirmationTimeoutMillis,
            )
            val taskCache = if (config.cacheEnabled) {
                DefaultTaskCache(
                    store = FileTaskCacheStore(File(appContext.filesDir, CACHE_FILE_NAME)),
                    matcher = TaskCacheMatcher(),
                    clock = RealClock(),
                )
            } else {
                null
            }
            controllerRef = TvAgentController(
                clock = RealClock(),
                config = currentConfig,
                deviceGateway = composite,
                llmClient = null,
                searchGateway = searchGateway,
                playbackOrchestrator = playbackOrchestrator,
                taskCache = taskCache,
                targetAppVersion = detection?.versionName ?: targetAppVersion(appContext),
                settingsRepository = repository,
                profileRepository = profiles,
                statusProvider = statusProvider,
                accessibilityEnabler = accessibilityEnabler,
                phoneAppApkProvider = {
                    runCatching { appContext.assets.open("phoneapp.apk") }.getOrNull()
                },
                localConfirmationGate = localConfirmationGate,
                auditLogger = auditLogger,
                visionClient = visionClientRef,
                activeAppPlugin = activePlugin?.plugin,
            )
            monitorRef = monitor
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
                        runCatching { shizukuGateway.refreshScreenSize() }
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

    /** 目标应用版本用于缓存失效；读取失败时返回 null，缓存不做版本约束。 */
    @Suppress("DEPRECATION")
    private fun targetAppVersion(context: Context): String? = runCatching {
        context.packageManager.getPackageInfo(config.targetPackageName, 0).versionName
    }.getOrNull()

    private fun displaySize(context: Context): ScreenSize {
        val metrics = context.resources.displayMetrics
        return ScreenSize(metrics.widthPixels, metrics.heightPixels)
    }
}
