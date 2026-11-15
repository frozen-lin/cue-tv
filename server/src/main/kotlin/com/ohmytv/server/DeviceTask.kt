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

/**
 * 电视本地取消入口的展示状态。
 *
 * 只在设备级任务槽被占用时出现：没有任务时留一个恒在的按钮会让遥控器多走一步，
 * 也分不清到底有没有东西可停。
 */
data class LocalCancelEntry(
    val visible: Boolean,
    val label: String,
)

/** 由任务槽占用者推导取消入口；[DeviceTaskOwner.deviceName] 已经过脱敏器。 */
fun buildLocalCancelEntry(owner: DeviceTaskOwner?): LocalCancelEntry {
    if (owner == null) {
        return LocalCancelEntry(visible = false, label = "取消任务")
    }
    val ownerName = owner.deviceName
    if (ownerName == null) {
        return LocalCancelEntry(visible = true, label = "取消当前任务")
    }
    val label = when (owner.kind) {
        DeviceTaskKind.AGENT -> "取消「$ownerName」的 Agent 任务"
        DeviceTaskKind.PLAY -> "取消「$ownerName」的播放任务"
    }
    return LocalCancelEntry(visible = true, label = label)
}
