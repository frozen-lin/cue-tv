package com.ohmytv.core.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PairingAddressTest {

    @Test
    fun `二维码内容包含 IP 端口和配对令牌`() {
        assertEquals(
            "http://192.168.1.5:8080/?pair=abc123",
            PairingAddress.build("192.168.1.5", 8080, "abc123"),
        )
    }

    @Test
    fun `展示地址不包含配对令牌`() {
        assertEquals(
            "http://192.168.1.5:8080",
            PairingAddress.displayUrl("192.168.1.5", 8080),
        )
    }

    @Test
    fun `非法端口被拒绝`() {
        val error = runCatching { PairingAddress.build("192.168.1.5", 0, "t") }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun `首次获取 IP 视为变化`() {
        val tracker = IpChangeTracker()

        val change = tracker.update("192.168.1.5")

        assertTrue(change.changed)
        assertNull(change.previous)
        assertEquals("192.168.1.5", change.current)
    }

    @Test
    fun `相同 IP 不触发更新`() {
        val tracker = IpChangeTracker()
        tracker.update("192.168.1.5")

        assertFalse(tracker.update("192.168.1.5").changed)
    }

    @Test
    fun `IP 变化和网络断开都触发更新`() {
        val tracker = IpChangeTracker()
        tracker.update("192.168.1.5")

        assertTrue(tracker.update("192.168.1.6").changed)
        assertTrue(tracker.update(null).changed)
        assertFalse(tracker.update(null).changed)
    }
}
