package com.ohmytv.agent

/** 开机恢复的纯逻辑，便于 JVM 测试。 */
object BootRecovery {
    const val ACTION_BOOT_COMPLETED: String = "android.intent.action.BOOT_COMPLETED"

    fun shouldStartService(action: String?): Boolean = action == ACTION_BOOT_COMPLETED
}
