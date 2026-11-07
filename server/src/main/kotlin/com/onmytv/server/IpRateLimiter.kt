package com.onmytv.server

import com.onmytv.core.time.Clock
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

    init {
        require(maxRequests > 0) { "限流次数必须大于 0" }
        require(windowMillis > 0) { "限流窗口必须大于 0" }
    }

    fun allow(clientIp: String): Boolean = synchronized(requests) {
        val now = clock.nowMillis()
        val queue = requests.getOrPut(clientIp) { ArrayDeque() }
        while (queue.isNotEmpty() && now - queue.first() >= windowMillis) {
            queue.removeFirst()
        }
        if (queue.size >= maxRequests) {
            false
        } else {
            queue.addLast(now)
            true
        }
    }
}

/**
 * 未认证 WebSocket 连接数上限，防止局域网内大量半认证连接占用资源。
 */
internal class UnauthenticatedConnectionLimiter(private val maxConnections: Int) {
    private val lock = Any()
    private var active = 0

    init {
        require(maxConnections > 0) { "未认证连接上限必须大于 0" }
    }

    fun tryAcquire(): Boolean = synchronized(lock) {
        if (active >= maxConnections) {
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
