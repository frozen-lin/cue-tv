package com.ohmytv.server.support

import com.ohmytv.core.time.Clock
import java.util.ArrayDeque

/**
 * 按客户端 IP 的滑动窗口限流。
 *
 * 只用于局域网内的小规模防护：配对兑换与 WebSocket 升级各自使用独立实例。
 */
internal class IpRateLimiter(
    private val clock: Clock,
    private val maxRequests: Int,
    private val windowMillis: Long,
) {
    private val requests = mutableMapOf<String, ArrayDeque<Long>>()
    private var lastSweepMillis: Long = 0L

    init {
        require(maxRequests > 0) { "限流次数必须大于 0" }
        require(windowMillis > 0) { "限流窗口必须大于 0" }
    }

    fun allow(clientIp: String): Boolean = synchronized(requests) {
        val now = clock.nowMillis()
        sweepExpired(now)
        val existing = requests[clientIp]
        if (existing != null) {
            while (existing.isNotEmpty() && now - existing.first() >= windowMillis) {
                existing.removeFirst()
            }
            if (existing.isEmpty()) {
                requests.remove(clientIp)
            }
        }
        val queue = requests.getOrPut(clientIp) { ArrayDeque() }
        if (queue.size >= maxRequests) {
            false
        } else {
            queue.addLast(now)
            true
        }
    }

    /** 定期清理长时间没有请求的 IP，避免限流表无界增长。 */
    private fun sweepExpired(now: Long) {
        if (lastSweepMillis != 0L && now - lastSweepMillis < windowMillis) {
            return
        }
        lastSweepMillis = now
        requests.entries.removeIf { (_, queue) ->
            queue.isEmpty() || now - queue.last() >= windowMillis
        }
    }

    internal fun trackedIpCount(): Int = synchronized(requests) { requests.size }
}

/**
 * 单条已认证连接上的设备命令限流。
 *
 * 观测会遍历整棵无障碍节点树并产生大量 binder IPC，必须限制频率，
 * 避免已认证连接把电视端刷成 CPU/IPC 放大器。
 */
internal class ConnectionCommandLimiter(
    private val maxCommands: Int,
    private val windowMillis: Long,
) {
    private val timestamps = ArrayDeque<Long>()

    init {
        require(maxCommands > 0) { "命令限流次数必须大于 0" }
        require(windowMillis > 0) { "命令限流窗口必须大于 0" }
    }

    fun allow(nowMillis: Long): Boolean = synchronized(timestamps) {
        while (timestamps.isNotEmpty() && nowMillis - timestamps.first() >= windowMillis) {
            timestamps.removeFirst()
        }
        if (timestamps.size >= maxCommands) {
            false
        } else {
            timestamps.addLast(nowMillis)
            true
        }
    }
}

/**
 * 未认证 WebSocket 连接数上限，防止局域网内大量半认证连接占用资源。
 *
 * 容量由调用方按当前状态给出：服务端用「已配对设备数 + 2」，
 * 既不会因为设备多而在冷启动时溢出，也不会给未配对设备留出固定名额。
 */
internal class UnauthenticatedConnectionLimiter(private val maxConnections: () -> Int) {
    private val lock = Any()
    private var active = 0

    init {
        require(maxConnections() > 0) { "未认证连接上限必须大于 0" }
    }

    fun tryAcquire(): Boolean = synchronized(lock) {
        if (active >= maxConnections()) {
            false
        } else {
            active += 1
            true
        }
    }

    fun release() {
        synchronized(lock) {
            if (active > 0) {
                active -= 1
            }
        }
    }

    fun activeCount(): Int = synchronized(lock) { active }
}
