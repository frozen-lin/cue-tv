package com.ohmytv.core.session

/**
 * 设备级连接表：控制会话随设备长期存在，每台设备同时最多一条 WebSocket 连接。
 *
 * 同一设备的新连接直接顶替旧连接，用于手机断网重连时顶掉尚未被服务端感知的半开连接；
 * 不同设备之间互不影响，ADR-0003 的单控制会话闸门因此删除。
 */
class DeviceConnectionRegistry {
    private data class Active(
        val deviceId: String,
        val connectionId: String,
    )

    private val lock = Any()
    private val byDevice = mutableMapOf<String, Active>()

    /** 登记连接；返回被顶替的旧 connectionId，没有顶替时返回 null。 */
    fun connect(deviceId: String, connectionId: String): String? = synchronized(lock) {
        val previous = byDevice.put(deviceId, Active(deviceId, connectionId))
        previous?.connectionId?.takeIf { it != connectionId }
    }

    /** 释放连接；只有设备的当前连接会被摘除，返回所属设备 ID。 */
    fun disconnect(connectionId: String): String? = synchronized(lock) {
        val active = byDevice.values.firstOrNull { it.connectionId == connectionId }
            ?: return@synchronized null
        byDevice.remove(active.deviceId)
        active.deviceId
    }

    /** 摘下设备的当前连接，返回 connectionId；设备被吊销时使用。 */
    fun remove(deviceId: String): String? = synchronized(lock) {
        byDevice.remove(deviceId)?.connectionId
    }

    fun isActiveConnection(connectionId: String): Boolean = synchronized(lock) {
        byDevice.values.any { it.connectionId == connectionId }
    }

    fun connectionOf(deviceId: String): String? = synchronized(lock) { byDevice[deviceId]?.connectionId }

    fun deviceOf(connectionId: String): String? = synchronized(lock) {
        byDevice.values.firstOrNull { it.connectionId == connectionId }?.deviceId
    }

    fun onlineDeviceIds(): Set<String> = synchronized(lock) { byDevice.keys.toSet() }

    fun isOnline(): Boolean = synchronized(lock) { byDevice.isNotEmpty() }
}
