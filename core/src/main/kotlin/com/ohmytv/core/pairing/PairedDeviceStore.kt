package com.ohmytv.core.pairing

/**
 * 已配对设备的持久化边界。
 *
 * 实现负责落盘与加密，调用方只看到 [PairedDevice] 明文模型。
 */
interface PairedDeviceStore {
    fun load(): PairedDeviceSnapshot

    fun save(snapshot: PairedDeviceSnapshot)

    fun clear()
}

/**
 * 设备列表与已分配的最大连接序号。
 *
 * [lastIssuedSeq] 与设备一起落盘，进程重启后序号继续递增；
 * 否则重启会从头分配序号，淘汰顺序被打乱。
 */
data class PairedDeviceSnapshot(
    val devices: List<PairedDevice> = emptyList(),
    val lastIssuedSeq: Long = 0L,
)
