package com.ohmytv.core.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeviceConnectionRegistryTest {
    private val registry = DeviceConnectionRegistry()

    @Test
    fun `不同设备可以同时在线`() {
        assertNull(registry.connect("device-a", "conn-1"))
        assertNull(registry.connect("device-b", "conn-2"))

        assertEquals(setOf("device-a", "device-b"), registry.onlineDeviceIds())
        assertTrue(registry.isActiveConnection("conn-1"))
        assertTrue(registry.isActiveConnection("conn-2"))
    }

    @Test
    fun `同一设备的新连接顶替旧连接`() {
        registry.connect("device-a", "conn-1")

        assertEquals("conn-1", registry.connect("device-a", "conn-2"))

        assertFalse(registry.isActiveConnection("conn-1"))
        assertTrue(registry.isActiveConnection("conn-2"))
        assertEquals("conn-2", registry.connectionOf("device-a"))
    }

    @Test
    fun `旧连接断开不会释放同一设备的新连接`() {
        registry.connect("device-a", "conn-1")
        registry.connect("device-a", "conn-2")

        assertNull(registry.disconnect("conn-1"))
        assertTrue(registry.isOnline())

        assertEquals("device-a", registry.disconnect("conn-2"))
        assertFalse(registry.isOnline())
    }

    @Test
    fun `移除设备会摘下它的当前连接`() {
        registry.connect("device-a", "conn-1")
        registry.connect("device-b", "conn-2")

        assertEquals("conn-1", registry.remove("device-a"))

        assertEquals(setOf("device-b"), registry.onlineDeviceIds())
        assertFalse(registry.isActiveConnection("conn-1"))
    }

    @Test
    fun `重复登记同一连接不会产生多余记录`() {
        registry.connect("device-a", "conn-1")

        assertNull(registry.connect("device-a", "conn-1"))
        assertEquals(setOf("device-a"), registry.onlineDeviceIds())
    }
}
