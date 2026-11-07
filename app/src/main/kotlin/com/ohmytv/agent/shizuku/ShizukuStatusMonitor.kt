package com.ohmytv.agent.shizuku

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import com.ohmytv.core.device.ShizukuState
import com.ohmytv.core.device.ShizukuStateResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

/**
 * 维护 Shizuku 的五状态。
 *
 * binder 是异步送达的：先用 sticky received listener 加短暂宽限避免启动瞬间误报未运行，
 * 之后定时刷新，捕捉外部授权变化；binder death 与重新送达都会立即更新状态。
 */
class ShizukuStatusMonitor(
    context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val graceMillis: Long = 800L,
    private val pollIntervalMillis: Long = 5_000L,
) {
    private val appContext: Context = context.applicationContext
    private val _state = MutableStateFlow(ShizukuState.DETECTING)
    val state: StateFlow<ShizukuState> = _state.asStateFlow()

    private val lock = Any()
    private var started = false
    private var initialGraceElapsed = false
    private var binderDead = false

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        synchronized(lock) {
            binderDead = false
            initialGraceElapsed = true
        }
        refresh()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        synchronized(lock) {
            binderDead = true
        }
        refresh()
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, _ ->
        if (requestCode == REQUEST_CODE) {
            refresh()
        }
    }

    fun start() {
        synchronized(lock) {
            if (started) {
                return
            }
            started = true
        }
        scope.launch(Dispatchers.Main.immediate) {
            registerListeners()
            delay(graceMillis)
            synchronized(lock) { initialGraceElapsed = true }
            refresh()
        }
        scope.launch(Dispatchers.Main.immediate) {
            while (true) {
                delay(pollIntervalMillis)
                if (initialGraceElapsed) {
                    refresh()
                }
            }
        }
    }

    /**
     * 必须从 MainActivity 前台调用；Android 10 的后台启动限制会阻止授权界面。
     */
    fun requestPermission(): Boolean {
        if (!isInstalled() || !pingBinder()) {
            refresh()
            return false
        }
        return runCatching {
            Shizuku.requestPermission(REQUEST_CODE)
            true
        }.onFailure {
            Log.w(TAG, "请求 Shizuku 授权失败", it)
        }.getOrDefault(false)
    }

    fun refresh(): ShizukuState {
        val state = computeState()
        _state.value = state
        return state
    }

    private fun computeState(): ShizukuState {
        if (!initialGraceElapsed) {
            return ShizukuState.DETECTING
        }
        val installed = isInstalled()
        if (!installed) {
            synchronized(lock) { binderDead = false }
            return ShizukuState.NOT_INSTALLED
        }
        val binderAlive = pingBinder()
        if (binderAlive) {
            synchronized(lock) { binderDead = false }
        }
        val unsupported = binderAlive && runCatching { Shizuku.isPreV11() }.getOrDefault(false)
        val permissionGranted = binderAlive && hasPermission()
        val dead = synchronized(lock) { binderDead } && !binderAlive
        return ShizukuStateResolver.resolve(
            installed = installed,
            binderAlive = binderAlive,
            permissionGranted = permissionGranted,
            binderDead = dead,
            unsupported = unsupported,
        )
    }

    private fun registerListeners() {
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        }.onFailure {
            Log.w(TAG, "注册 Shizuku 监听器失败", it)
        }
    }

    private fun isInstalled(): Boolean = runCatching {
        appContext.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        true
    }.getOrElse { false }

    private fun pingBinder(): Boolean =
        runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    private fun hasPermission(): Boolean = runCatching {
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    private companion object {
        const val TAG = "ShizukuStatus"
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val REQUEST_CODE = 4104
    }
}
