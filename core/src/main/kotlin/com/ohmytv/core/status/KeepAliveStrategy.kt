package com.ohmytv.core.status

/**
 * 保活模式。
 *
 * 只描述「用哪种方式保活」，具体动作由 app 层策略实现持有 Android 引用后完成。
 * 前台服务仅预留枚举，当前没有实现。
 */
enum class KeepAliveMode {
    /** 画中画保活，当前默认且唯一实现的策略。 */
    PIP,
    /** 前台服务保活，枚举预留。 */
    FOREGROUND_SERVICE,
    /** 不保活。 */
    NONE,
}

/**
 * 保活策略契约。
 *
 * 只暴露 [mode]；进入/退出保活等需要 Android 引用的动作不进 `core`，
 * 由 app 层实现类自行持有 Activity 或 Service 引用。
 */
interface KeepAliveStrategy {
    fun mode(): KeepAliveMode
}

/**
 * 把保活策略映射为 [RuntimeStatus.keepAliveMode] 的取值。
 *
 * 未装配策略时返回 null，与快照字段的可空语义一致。
 */
fun keepAliveModeValue(strategy: KeepAliveStrategy?): String? =
    strategy?.mode()?.name?.lowercase()
