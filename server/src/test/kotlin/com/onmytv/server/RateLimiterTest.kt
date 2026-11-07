package com.onmytv.server

import com.onmytv.testkit.FakeClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IpRateLimiterTest {
    @Test
    fun `窗口内超过上限会被拒绝并在时间推进后恢复`() {
        val clock = FakeClock()
        val limiter = IpRateLimiter(clock, maxRequests = 3, windowMillis = 1_000L)

        repeat(3) { assertTrue(limiter.allow("10.0.0.1")) }
        assertFalse(limiter.allow("10.0.0.1"))
        assertTrue(limiter.allow("10.0.0.2"))

        clock.advanceBy(1_001L)
        assertTrue(limiter.allow("10.0.0.1"))
    }

    @Test
    fun `合法请求不会被误伤`() {
        val clock = FakeClock()
        val limiter = IpRateLimiter(clock, maxRequests = 10, windowMillis = 60_000L)

        repeat(10) { assertTrue(limiter.allow("192.168.1.20")) }
    }
}

class UnauthenticatedConnectionLimiterTest {
    @Test
    fun `超过并发上限会被拒绝并可在释放后重新获取`() {
        val limiter = UnauthenticatedConnectionLimiter(maxConnections = 2)

        assertTrue(limiter.tryAcquire())
        assertTrue(limiter.tryAcquire())
        assertFalse(limiter.tryAcquire())
        assertEquals(2, limiter.activeCount())

        limiter.release()
        assertTrue(limiter.tryAcquire())
        assertEquals(2, limiter.activeCount())
    }
}
