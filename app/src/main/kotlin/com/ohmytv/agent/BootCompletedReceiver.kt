package com.ohmytv.agent

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * 电视重启后拉起前台服务。
 *
 * Android 10 允许从 BOOT_COMPLETED 启动前台服务；Shizuku 需要用户重新激活，
 * 设置页和主页会根据 Shizuku 状态显示激活命令。
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (!BootRecovery.shouldStartService(intent?.action)) {
            return
        }
        val serviceIntent = Intent(context, TvAgentService::class.java)
            .putExtra(TvAgentService.EXTRA_FROM_BOOT, true)
        runCatching {
            ContextCompat.startForegroundService(context, serviceIntent)
        }.onFailure {
            Log.e(TAG, "开机恢复启动前台服务失败", it)
        }
    }

    private companion object {
        const val TAG = "BootCompleted"
    }
}
