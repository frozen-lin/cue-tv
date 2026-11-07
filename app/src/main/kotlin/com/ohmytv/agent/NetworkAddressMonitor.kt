package com.ohmytv.agent

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import com.ohmytv.core.net.IpChangeTracker
import com.ohmytv.core.net.LanIpProvider
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 监听默认网络变化并在 IP 改变时回调。
 *
 * 回调统一 post 到主线程，Activity 可以直接刷新二维码和地址。
 * 网络断开时回调 null，界面应显示“未获取到 IP”。
 */
class NetworkAddressMonitor(
    context: Context,
    private val lanIpProvider: LanIpProvider,
    private val onIpChanged: (String?) -> Unit,
) {
    private val connectivityManager: ConnectivityManager? =
        context.getSystemService(ConnectivityManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val tracker = IpChangeTracker()
    private var registered = false

    /** 单线程执行网卡枚举，避免 ConnectivityManager 回调与主线程并发访问 tracker。 */
    @Volatile
    private var executor: ExecutorService? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            refresh()
        }

        override fun onLost(network: Network) {
            refresh()
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities,
        ) {
            refresh()
        }
    }

    fun start() {
        if (registered) {
            return
        }
        val manager = connectivityManager ?: return
        executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "tv-agent-ip-monitor").apply { isDaemon = true }
        }
        runCatching {
            manager.registerDefaultNetworkCallback(callback)
            registered = true
        }
        refresh()
    }

    fun stop() {
        if (registered) {
            runCatching { connectivityManager?.unregisterNetworkCallback(callback) }
            registered = false
        }
        executor?.shutdownNow()
        executor = null
    }

    fun refreshNow() {
        refresh()
    }

    private fun refresh() {
        val currentExecutor = executor ?: return
        runCatching {
            currentExecutor.execute {
                val current = lanIpProvider.currentIpv4()
                val change = tracker.update(current)
                if (change.changed) {
                    mainHandler.post { onIpChanged(change.current) }
                }
            }
        }
    }
}
