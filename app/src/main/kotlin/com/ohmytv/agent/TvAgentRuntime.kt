package com.ohmytv.agent

import android.content.Context
import com.ohmytv.agent.accessibility.AccessibilityDeviceGateway
import com.ohmytv.agent.accessibility.ServiceAccessibilitySession
import com.ohmytv.agent.accessibility.TvAccessibilityService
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
import com.ohmytv.core.playback.PlaybackOrchestrator
import com.ohmytv.core.search.DefaultSearchBaseUrlProvider
import com.ohmytv.core.search.HttpUrlConnectionSearchTransport
import com.ohmytv.core.search.RemoteThenUiSearchGateway
import com.ohmytv.core.search.SearchUiFallback
import com.ohmytv.server.RealClock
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

    val config: TvAgentConfig = TvAgentConfig(
        // 调试构建额外允许启动假影视仓，发布构建只允许真实目标应用。
        extraAllowedLaunchPackages = if (BuildConfig.DEBUG) setOf(MOCK_APP_PACKAGE) else emptySet(),
    )
    private val lock = Any()
    private val runtimeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var controllerRef: TvAgentController? = null

    @Volatile
    private var monitorRef: ShizukuStatusMonitor? = null

    private var server: TvAgentServer? = null
    private var generation = 0L

    val controller: TvAgentController
        get() = controllerRef ?: error("TvAgentRuntime 尚未初始化")

    /** Shizuku 状态流；初始化后可用。 */
    val shizukuState: StateFlow<ShizukuState>?
        get() = monitorRef?.state

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        synchronized(lock) {
            if (controllerRef != null) {
                return
            }
            val monitor = ShizukuStatusMonitor(appContext)
            monitor.start()
            val volumeReader = AndroidVolumeReader(appContext)
            val blackScreenDetector = BitmapBlackScreenDetector()
            val shizukuGateway = ShizukuDeviceGateway(
                stateProvider = { monitor.state.value },
                shell = ShizukuShellRunner(),
                screenSizeProvider = { displaySize(appContext) },
                targetPackage = config.targetPackageName,
                volumeReader = { volumeReader.read() },
                blackScreenDetector = { bytes -> blackScreenDetector.isBlack(bytes) },
            )
            val accessibilityGateway = AccessibilityDeviceGateway(
                sessionProvider = {
                    TvAccessibilityService.current()?.let(::ServiceAccessibilitySession)
                },
                config = config,
            )
            val composite = CompositeDeviceGateway(
                shizuku = shizukuGateway,
                accessibility = accessibilityGateway,
                shizukuStateProvider = { monitor.state.value },
            )
            val searchGateway = RemoteThenUiSearchGateway(
                transport = HttpUrlConnectionSearchTransport(),
                baseUrlProvider = DefaultSearchBaseUrlProvider(config.remoteSearchPort) {
                    NetworkAddress.findLanIpv4()
                },
                // 搜索观测与 UI 回退都走复合通道，Shizuku 可用时优先 Shizuku。
                deviceGateway = composite,
                uiSearch = SearchUiFallback(composite, config.targetPackageName),
            )
            val playbackOrchestrator = PlaybackOrchestrator(
                device = composite,
                searchGateway = searchGateway,
                clock = RealClock(),
                targetPackageName = config.targetPackageName,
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
                config = config,
                deviceGateway = composite,
                llmClient = buildLlmClient(),
                searchGateway = searchGateway,
                playbackOrchestrator = playbackOrchestrator,
                taskCache = taskCache,
                targetAppVersion = targetAppVersion(appContext),
            )
            monitorRef = monitor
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

    /**
     * 运行时注入 LLM 配置。配置 UI 由工单 11 提供；
     * 这里只暴露给设置页或测试使用的入口。
     */
    fun configureLlm(baseUrl: String, apiKey: String, model: String) {
        controller.updateLlmClient(
            OpenAiCompatibleLlmClient(
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = model,
            ),
        )
    }

    /** 清除 LLM 配置，网页发送文字时返回“LLM 未配置”。 */
    fun clearLlm() {
        controller.updateLlmClient(null)
    }

    private fun buildLlmClient(): OpenAiCompatibleLlmClient? {
        if (!config.hasLlmConfig()) {
            return null
        }
        return OpenAiCompatibleLlmClient(
            baseUrl = requireNotNull(config.llmBaseUrl),
            apiKey = requireNotNull(config.llmApiKey),
            model = requireNotNull(config.llmModel),
        )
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
