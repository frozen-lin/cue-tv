package com.ohmytv.core.device

/** Shizuku 的可用状态。 */
enum class ShizukuState {
    /** 刚启动，binder 还没送达，处于宽限期内。 */
    DETECTING,

    /** 设备上没有安装 Shizuku。 */
    NOT_INSTALLED,

    /** 已安装，但 Shizuku server 未启动。 */
    NOT_RUNNING,

    /** Shizuku server 已启动，但本应用未获得授权。 */
    UNAUTHORIZED,

    /** 已授权，可以执行 shell 命令。 */
    READY,

    /** 之前收到过 binder，但 Shizuku 进程已断开。 */
    BINDER_DEAD,

    /** 系统版本过低，不支持当前 Shizuku 版本。 */
    UNSUPPORTED,
    ;

    /** 只有 READY 可以执行 shell 命令。 */
    fun isReady(): Boolean = this == READY
}

/**
 * 五状态判定的纯函数实现，便于 JVM 单测覆盖。
 *
 * 判定顺序：系统不支持 > 未安装 > binder 可用 > binder 已断开 > 未运行。
 */
object ShizukuStateResolver {
    fun resolve(
        installed: Boolean,
        binderAlive: Boolean,
        permissionGranted: Boolean,
        binderDead: Boolean,
        unsupported: Boolean = false,
    ): ShizukuState = when {
        unsupported -> ShizukuState.UNSUPPORTED
        !installed -> ShizukuState.NOT_INSTALLED
        binderAlive && permissionGranted -> ShizukuState.READY
        binderAlive -> ShizukuState.UNAUTHORIZED
        binderDead -> ShizukuState.BINDER_DEAD
        else -> ShizukuState.NOT_RUNNING
    }
}

/** Shizuku 状态对应的中文文案与激活引导，供 TV 界面和网页复用。 */
object ShizukuGuidance {
    const val ACTIVATION_COMMAND: String =
        "adb connect <电视IP>:5555\n" +
            "adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh\n" +
            "若没有 start.sh，改用：\n" +
            "adb shell /data/app/moe.shizuku.privileged.api-*/lib/arm/libshizuku.so"

    fun label(state: ShizukuState): String = when (state) {
        ShizukuState.DETECTING -> "检测中"
        ShizukuState.NOT_INSTALLED -> "未安装"
        ShizukuState.NOT_RUNNING -> "未运行"
        ShizukuState.UNAUTHORIZED -> "未授权"
        ShizukuState.READY -> "可用"
        ShizukuState.BINDER_DEAD -> "连接已断开"
        ShizukuState.UNSUPPORTED -> "系统不支持"
    }

    fun activationHint(state: ShizukuState): String? = when (state) {
        ShizukuState.READY -> null
        ShizukuState.NOT_INSTALLED ->
            "请先在电视上安装 Shizuku，然后执行：\n$ACTIVATION_COMMAND"

        ShizukuState.NOT_RUNNING ->
            "Shizuku 服务未运行，请在电脑执行：\n$ACTIVATION_COMMAND"

        ShizukuState.BINDER_DEAD ->
            "Shizuku 连接已断开，请重新激活：\n$ACTIVATION_COMMAND"

        ShizukuState.UNAUTHORIZED ->
            "请在电视上点击“授权 Shizuku”，并在弹窗中选择允许。"

        ShizukuState.DETECTING -> "正在检测 Shizuku 状态，请稍候。"
        ShizukuState.UNSUPPORTED -> "当前系统版本过低，无法使用 Shizuku 通道。"
    }
}
