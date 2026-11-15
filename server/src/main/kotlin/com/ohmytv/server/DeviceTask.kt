package com.ohmytv.server

/** 设备任务的互斥类型：同一设备同一时间只允许一个播放或 Agent 任务。 */
enum class DeviceTaskKind {
    PLAY,
    AGENT,
}

/** 当前占用设备任务槽的设备与设备名，让 DEVICE_BUSY 文案能指出是哪台设备。 */
data class DeviceTaskOwner(
    val kind: DeviceTaskKind,
    val deviceName: String?,
)

/**
 * 设备任务槽：任务挂设备而不是连接，手机断线不会取消任务。
 *
 * 槽本身也是取消入口：任一已配对设备或电视本地都能停下任务，
 * 具体取消动作由任务自己登记（Agent 要先置取消标志再取消协程，播放直接取消协程）。
 */
class DeviceTaskSlot internal constructor(
    val deviceId: String,
    val kind: DeviceTaskKind,
) {
    private val lock = Any()
    private var cancelAction: (() -> Unit)? = null
    private var cancelRequested = false

    /**
     * 任务启动后登记取消动作。
     *
     * 取消可能来自另一台设备，早于登记到达；这种情况在登记时立即补执行，
     * 否则任务会在没人能停的状态下继续跑。
     */
    fun onCancel(action: () -> Unit) {
        val runNow = synchronized(lock) {
            cancelAction = action
            cancelRequested
        }
        if (runNow) {
            action()
        }
    }

    internal fun requestCancel() {
        val action = synchronized(lock) {
            cancelRequested = true
            cancelAction
        }
        action?.invoke()
    }
}
