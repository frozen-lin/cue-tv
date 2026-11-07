package com.ohmytv.server

import com.ohmytv.core.session.ControlSessionRegistry
import com.ohmytv.core.session.SessionStore
import com.ohmytv.core.session.SessionValidation
import com.ohmytv.testkit.FakeClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SessionStoreTest {
    private val clock = FakeClock()
    private val store = SessionStore(clock)

    @Test
    fun `新会话在二十四小时内有效`() {
        val issued = store.create()

        val validation = store.validate(issued.token)

        val valid = assertIs<SessionValidation.Valid>(validation)
        assertEquals(issued.expiresAtMillis, valid.expiresAtMillis)
    }

    @Test
    fun `超过二十四小时的会话会被拒绝`() {
        val issued = store.create()
        clock.advanceBy(24 * 60 * 60 * 1000L + 1L)

        assertEquals(SessionValidation.Expired, store.validate(issued.token))
    }

    @Test
    fun `注销后的会话会被拒绝`() {
        val issued = store.create()
        store.revoke(issued.token)

        assertEquals(SessionValidation.Unknown, store.validate(issued.token))
    }

    @Test
    fun `会话令牌为 32 字节随机数的 Base64URL 无填充编码`() {
        val token = store.create().token

        assertTrue(Regex("^[A-Za-z0-9_-]{43}$").matches(token), "实际令牌长度 ${token.length}")
    }

    @Test
    fun `每次会话令牌都不同`() {
        val first = store.create()
        val second = store.create()

        assertTrue(first.token != second.token)
    }
}

class ControlSessionRegistryTest {
    private val registry = ControlSessionRegistry()

    @Test
    fun `同一时间只允许一个连接持有控制权`() {
        assertTrue(registry.tryAcquire(sessionId = "session-1", connectionId = "conn-1"))
        assertFalse(registry.tryAcquire(sessionId = "session-2", connectionId = "conn-2"))
    }

    @Test
    fun `释放后其它会话可以接管`() {
        registry.tryAcquire(sessionId = "session-1", connectionId = "conn-1")
        registry.release("conn-1")

        assertTrue(registry.tryAcquire(sessionId = "session-2", connectionId = "conn-2"))
        assertFalse(registry.tryAcquire(sessionId = "session-1", connectionId = "conn-3"))
    }

    @Test
    fun `同一会话的新连接可以接管旧连接`() {
        assertTrue(registry.tryAcquire(sessionId = "session-1", connectionId = "conn-1"))
        assertTrue(registry.tryAcquire(sessionId = "session-1", connectionId = "conn-2"))

        assertFalse(registry.isActiveConnection("conn-1"))
        assertTrue(registry.isActiveConnection("conn-2"))
    }
}
