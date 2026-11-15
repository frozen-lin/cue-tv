package com.ohmytv.core.pairing

import com.ohmytv.core.time.Clock

/** 已配对设备上限；第 11 台配对成功时挤出最久未连接的一台。 */
const val MAX_PAIRED_DEVICES: Int = 10

/**
 * 配对登记结果。
 *
 * [evicted] 非空表示本次配对挤掉了一台旧设备，调用方需要断开它的连接；
 * 若它正在跑任务，先取消任务再断开。
 */
data class PairedDeviceRegistration(
    val device: PairedDevice,
    val evicted: PairedDevice?,
)

/**
 * 已配对设备的登记簿：容量上限、连接序号分配与淘汰。
 *
 * 淘汰顺序只由单调递增的连接序号决定，不比较时间戳，
 * 因此电视长期断电、时钟回拨或跨时区都不会打乱顺序。
 * 序号随快照落盘，进程重启后继续递增。
 */
class PairedDeviceRegistry(
    private val store: PairedDeviceStore,
    private val clock: Clock,
) {

    private val lock = Any()

    /** 全部已配对设备，按配对顺序返回。 */
    fun list(): List<PairedDevice> = synchronized(lock) {
        store.load().devices
    }

    /** 按明文凭据查找设备，不改变最近连接序号；供只读的 HTTP 接口鉴权使用。 */
    fun find(rawCredential: String): PairedDevice? = synchronized(lock) {
        if (rawCredential.isBlank()) {
            return@synchronized null
        }
        val hash = DeviceCredential.hash(rawCredential)
        store.load().devices.firstOrNull { it.credentialHash == hash }
    }

    /**
     * 用明文凭据认证设备：命中即把它提升为最近使用，避免最常使用的手机被淘汰。
     *
     * 认证成功等价于一次连接，因此这里复用 [touch] 的序号分配；凭据无效时返回 null。
     */
    fun authenticate(rawCredential: String): PairedDevice? =
        find(rawCredential)?.let { touch(it.id) }

    /**
     * 登记一台设备并分配最新的连接序号。
     *
     * 同一 [id] 重复登记视为重新配对：只更新凭据与序号，不占用新名额、不触发淘汰。
     * 名额已满时挤出连接序号最小的那台。
     */
    fun register(id: String, name: String, credentialHash: String): PairedDeviceRegistration =
        synchronized(lock) {
            val snapshot = store.load()
            val isNew = snapshot.devices.none { it.id == id }
            val remaining = snapshot.devices.filterNot { it.id == id }
            val evicted = if (isNew && remaining.size >= MAX_PAIRED_DEVICES) {
                remaining.minByOrNull { it.lastConnectedSeq }
            } else {
                null
            }
            val seq = nextSeq(snapshot)
            val device = PairedDevice(
                id = id,
                name = name,
                credentialHash = credentialHash,
                lastConnectedSeq = seq,
                pairedAtMillis = clock.nowMillis(),
            )
            val devices = remaining.filterNot { it.id == evicted?.id } + device
            store.save(PairedDeviceSnapshot(devices = devices, lastIssuedSeq = seq))
            PairedDeviceRegistration(device = device, evicted = evicted)
        }

    /** 记录一次连接，把设备提升为最近使用；设备未配对时返回 null。 */
    fun touch(id: String): PairedDevice? = synchronized(lock) {
        val snapshot = store.load()
        val current = snapshot.devices.firstOrNull { it.id == id } ?: return@synchronized null
        val seq = nextSeq(snapshot)
        val updated = current.copy(lastConnectedSeq = seq)
        store.save(
            snapshot.copy(
                devices = snapshot.devices.map { if (it.id == id) updated else it },
                lastIssuedSeq = seq,
            ),
        )
        updated
    }

    /** 移除一台设备；用于电视端手动移除与淘汰后的收尾。设备不存在时返回 null。 */
    fun remove(id: String): PairedDevice? = synchronized(lock) {
        val snapshot = store.load()
        val target = snapshot.devices.firstOrNull { it.id == id } ?: return@synchronized null
        store.save(snapshot.copy(devices = snapshot.devices.filterNot { it.id == id }))
        target
    }

    /**
     * 下一个连接序号。
     *
     * 同时参考快照里已分配的最大值，避免快照被写坏或从旧备份恢复后重复分配序号。
     */
    private fun nextSeq(snapshot: PairedDeviceSnapshot): Long =
        maxOf(snapshot.lastIssuedSeq, snapshot.devices.maxOfOrNull { it.lastConnectedSeq } ?: 0L) + 1
}
