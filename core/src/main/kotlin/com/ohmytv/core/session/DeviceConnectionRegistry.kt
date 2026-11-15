package com.ohmytv.core.session

/**
 * 设备级连接表：控制会话随设备长期存在，每台设备同时最多一条 WebSocket 连接。
 *
 * 同一设备的新连接直接顶替旧连接，用于手机断网重连时顶掉尚未被服务端感知的半开连接；
 * 不同设备之间互不影响，ADR-0003 的单控制会话闸门因此删除。
 */
class DeviceConnectionRegistry {
    private val lock = Any()

    /** 设备 ID 到当前连接 ID；设备 ID 本身就是键，不再在值里重复保存一份。 */
    private val byDevice = mutableMapOf<String, String>()

    /** 登记连接；返回被顶替的旧 connectionId，没有顶替时返回 null。 */
    fun connect(deviceId: String, connectionId: String): String? = synchronized(lock) {
        byDevice.put(deviceId, connectionId)?.takeIf { it != connectionId }
    }

    /** 释放连接；只有设备的当前连接会被摘除，返回所属设备 ID。 */
    fun disconnect(connectionId: String): String? = synchronized(lock) {
        val deviceId = byDevice.entries.firstOrNull { it.value == connectionId }?.key
            ?: return@synchronized null
        byDevice.remove(deviceId)
        deviceId
    }

    /** 摘下设备的当前连接，返回 connectionId；设备被吊销时使用。 */
    fun remove(deviceId: String): String? = synchronized(lock) { byDevice.remove(deviceId) }

    fun isActiveConnection(connectionId: String): Boolean = synchronized(lock) {
        byDevice.containsValue(connectionId)
    }

    fun connectionOf(deviceId: String): String? = synchronized(lock) { byDevice[deviceId] }

    fun deviceOf(connectionId: String): String? = synchronized(lock) {
        byDevice.entries.firstOrNull { it.value == connectionId }?.key
    }

    fun onlineDeviceIds(): Set<String> = synchronized(lock) { byDevice.keys.toSet() }

    fun isOnline(): Boolean = synchronized(lock) { byDevice.isNotEmpty() }
}
