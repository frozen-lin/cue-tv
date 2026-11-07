package com.ohmytv.agent

import com.ohmytv.agent.accessibility.AccessibilityDeviceGateway
import com.ohmytv.agent.accessibility.ServiceAccessibilitySession
import com.ohmytv.agent.accessibility.TvAccessibilityService
import com.ohmytv.core.search.DefaultSearchBaseUrlProvider
import com.ohmytv.core.search.HttpUrlConnectionSearchTransport
import com.ohmytv.core.search.RemoteThenUiSearchGateway
import com.ohmytv.core.search.SearchUiFallback
import com.ohmytv.server.RealClock
import com.ohmytv.server.TvAgentConfig
import com.ohmytv.server.TvAgentController
import com.ohmytv.server.TvAgentServer

/**
 * 应用进程内的服务器单例。
 *
 * Activity 只读取 [controller] 的状态流，Service 负责服务器的启动与停止。
 * 使用 generation 计数避免服务重建时旧的异步 stop 误停新服务器。
 */
object TvAgentRuntime {
    private const val MOCK_APP_PACKAGE: String = "com.ohmytv.mockapp"

    val config: TvAgentConfig = TvAgentConfig(
        // 调试构建额外允许启动假影视仓，发布构建只允许真实目标应用。
        extraAllowedLaunchPackages = if (BuildConfig.DEBUG) setOf(MOCK_APP_PACKAGE) else emptySet(),
    )
    private val accessibilityGateway: AccessibilityDeviceGateway = AccessibilityDeviceGateway(
        sessionProvider = {
            TvAccessibilityService.current()?.let(::ServiceAccessibilitySession)
        },
        config = config,
    )
    private val searchGateway: RemoteThenUiSearchGateway = RemoteThenUiSearchGateway(
        transport = HttpUrlConnectionSearchTransport(),
        baseUrlProvider = DefaultSearchBaseUrlProvider(config.remoteSearchPort) {
            NetworkAddress.findLanIpv4()
        },
        deviceGateway = accessibilityGateway,
        uiSearch = SearchUiFallback(accessibilityGateway, config.targetPackageName),
    )
    val controller: TvAgentController = TvAgentController(
        clock = RealClock(),
        config = config,
        deviceGateway = accessibilityGateway,
        searchGateway = searchGateway,
    )

    private val lock = Any()
    private var server: TvAgentServer? = null
    private var generation = 0L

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
}
