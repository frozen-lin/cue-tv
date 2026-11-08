package com.ohmytv.server
import com.ohmytv.server.support.RealClock

import io.ktor.server.cio.CIO
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 生产环境服务器入口，供 Android 前台服务启动与停止。
 *
 * 与测试宿主共用 [installTvAgent]，避免协议实现分叉。
 * 启动顺序：先成功绑定端口，再签发配对令牌并启动轮换；失败时不展示可用二维码。
 */
class TvAgentServer(
    val controller: TvAgentController = TvAgentController(RealClock()),
    private val config: TvAgentConfig = controller.config,
) {
    private val lock = Any()
    private var engine: ApplicationEngine? = null
    private var refreshJob: Job? = null
    private var refreshScope: CoroutineScope? = null

    fun start() {
        synchronized(lock) {
            if (engine != null) {
                return
            }
            val server = embeddedServer(CIO, port = config.port, host = "0.0.0.0") {
                installTvAgent(config, controller)
            }
            try {
                server.start()
            } catch (error: Throwable) {
                runCatching { server.stop(gracePeriodMillis = 0, timeoutMillis = 0) }
                controller.reportServerError("服务启动失败：端口 ${config.port} 可能被占用")
                throw error
            }

            engine = server
            controller.clearServerError()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            refreshScope = scope
            controller.issuePairingToken()
            refreshJob = scope.launch { rotatePairingToken() }
        }
    }

    fun stop() {
        val currentEngine: ApplicationEngine?
        val currentJob: Job?
        val currentScope: CoroutineScope?
        synchronized(lock) {
            currentEngine = engine
            currentJob = refreshJob
            currentScope = refreshScope
            engine = null
            refreshJob = null
            refreshScope = null
        }
        currentJob?.cancel()
        currentEngine?.let {
            runCatching { it.stop(gracePeriodMillis = 200, timeoutMillis = 1_500) }
        }
        currentScope?.cancel()
        controller.clearServerError()
    }

    /**
     * 在过期前约 10% 的时间轮换二维码令牌，避免电视展示即将失效的二维码。
     */
    private suspend fun rotatePairingToken() {
        while (true) {
            delay(config.pairingTtlMillis - config.pairingTtlMillis / 10L)
            controller.issuePairingToken()
        }
    }
}
