package com.ohmytv.core.session

/**
 * 单控制会话闸门。
 *
 * 同一时间只允许一个控制会话。不同会话（第二台设备）会被拒绝，
 * 而不是静默顶掉第一台；同一会话的新连接可以接管尚未释放的旧连接，
 * 用于手机断网后快速重连。
 */
class ControlSessionRegistry {
    private data class Active(
        val sessionId: String,
        val connectionId: String,
    )

    private val lock = Any()
    private var active: Active? = null

    fun tryAcquire(sessionId: String, connectionId: String): Boolean = synchronized(lock) {
        val current = active
        when {
            current == null -> {
                active = Active(sessionId, connectionId)
                true
            }

            current.sessionId == sessionId -> {
                // 同一会话的新连接接管旧连接，避免半开连接阻塞断线重连。
                active = Active(sessionId, connectionId)
                true
            }

            else -> false
        }
    }

    fun release(connectionId: String): Boolean = synchronized(lock) {
        if (active?.connectionId == connectionId) {
            active = null
            true
        } else {
            false
        }
    }

    fun isActive(): Boolean = synchronized(lock) { active != null }

    fun isActiveConnection(connectionId: String): Boolean = synchronized(lock) {
        active?.connectionId == connectionId
    }
}
