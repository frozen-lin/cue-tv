package com.ohmytv.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log
import com.ohmytv.server.TvAgentServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 承载局域网服务器的前台服务。
 *
 * 使用 START_STICKY，系统回收后尽量重新启动；服务器绑定端口在后台线程完成。
 */
class TvAgentService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // 独立于 scope 的停止作用域：onDestroy 中 scope 会被取消，停止不能跑在主线程。
    private val stopScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var destroyed = false

    @Volatile
    private var currentServer: TvAgentServer? = null

    override fun onCreate() {
        super.onCreate()
        // 服务可能先于 Activity 启动，必须先组装设备通道与控制器。
        TvAgentRuntime.initialize(applicationContext)
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        scope.launch {
            val started = runCatching { TvAgentRuntime.startServer() }
                .onFailure { Log.e(TAG, "TV 端服务器启动失败", it) }
                .getOrNull()
            if (started != null) {
                currentServer = started
                if (destroyed) {
                    TvAgentRuntime.stopServer(started)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.getBooleanExtra(EXTRA_FROM_BOOT, false) == true) {
            // 重启后 Shizuku 需要重新激活，通知里直接给出提示。
            startForeground(NOTIFICATION_ID, buildNotification(fromBoot = true))
        }
        return START_STICKY
    }

    override fun onDestroy() {
        destroyed = true
        val toStop = currentServer
        if (toStop != null) {
            // 独立 IO 作用域异步停止，避免主线程等待 Ktor 关闭；只停本服务实例。
            stopScope.launch { TvAgentRuntime.stopServer(toStop) }
        }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(fromBoot: Boolean = false): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tv_agent_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(
                getString(
                    if (fromBoot) {
                        R.string.notification_text_boot
                    } else {
                        R.string.notification_text
                    },
                ),
            )
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val EXTRA_FROM_BOOT: String = "from_boot"

        private const val TAG = "TvAgentService"
        private const val CHANNEL_ID = "tv_agent_server"
        private const val NOTIFICATION_ID = 1001
    }
}
