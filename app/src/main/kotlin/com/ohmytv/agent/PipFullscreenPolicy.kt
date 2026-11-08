package com.ohmytv.agent

/**
 * 画中画与全屏恢复的纯判断逻辑。
 *
 * Activity 只负责收集状态并执行动作；何时进入画中画、何时因用户重新打开
 * 应用而退出画中画，都收敛到这里，便于 JVM 单测。
 */
internal object PipFullscreenPolicy {

    /** 进入画中画后，系统回调 onResume 的宽限时间。 */
    const val ENTRY_GRACE_MS: Long = 1_500L

    /** 两次全屏重启的最小间隔，避免任务被复用到画中画时形成重启循环。 */
    const val RESTART_DEBOUNCE_MS: Long = 3_000L

    /** 离开前台时是否应该进入画中画。 */
    fun shouldEnterPip(
        isInPip: Boolean,
        isFinishing: Boolean,
        skipNextLeave: Boolean,
    ): Boolean = !isInPip && !isFinishing && !skipNextLeave

    /**
     * 是否应该退出画中画并重启全屏页面。
     *
     * [enteredPipAt] 和 [lastRestartAt] 为 0 表示没有对应记录；
     * [now] 由调用方传入单调时钟，便于测试。
     */
    fun shouldRestartForFullscreen(
        isInPip: Boolean,
        enteredPipAt: Long,
        lastRestartAt: Long,
        now: Long,
        restarting: Boolean,
    ): Boolean {
        if (!isInPip || restarting) {
            return false
        }
        if (enteredPipAt != 0L && now - enteredPipAt < ENTRY_GRACE_MS) {
            return false
        }
        if (lastRestartAt != 0L && now - lastRestartAt < RESTART_DEBOUNCE_MS) {
            return false
        }
        return true
    }
}
