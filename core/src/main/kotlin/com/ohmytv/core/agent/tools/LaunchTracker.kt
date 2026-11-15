package com.ohmytv.core.agent.tools

/**
 * 最近一次启动应用的目标包名。
 *
 * 只用于 finish 校验：当任务最后一步是 launch_app 时，finish 必须确认
 * 前台确实是该应用，避免模型把失败的启动描述成成功。
 */
class LaunchTracker {

    @Volatile
    private var lastLaunched: String? = null

    fun record(packageName: String) {
        lastLaunched = packageName
    }

    /** 读取后不清除；非启动动作由注册表调用 [clear] 使其失效。 */
    fun lastPackage(): String? = lastLaunched

    fun clear() {
        lastLaunched = null
    }
}
