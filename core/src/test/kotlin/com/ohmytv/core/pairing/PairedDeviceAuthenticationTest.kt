package com.ohmytv.core.pairing

import com.ohmytv.testkit.FakeClock
import com.ohmytv.testkit.InMemoryPairedDeviceStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PairedDeviceAuthenticationTest {
    private val clock = FakeClock()
    private val store = InMemoryPairedDeviceStore()
    private val registry = PairedDeviceRegistry(store, clock)

    @Test
    fun `每次签发的凭据互不相同且各自认证到对应设备`() {
        val living = DeviceCredential.issue()
        val bedroom = DeviceCredential.issue()
        registry.register("device-a", "客厅手机", DeviceCredential.hash(living))
        registry.register("device-b", "卧室手机", DeviceCredential.hash(bedroom))

        assertEquals("device-a", registry.authenticate(living)?.id)
        assertEquals("device-b", registry.authenticate(bedroom)?.id)
        // 未登记的凭据认证失败。
        assertNull(registry.authenticate(DeviceCredential.issue()))
    }

    @Test
    fun `凭据认证命中后把设备提升为最近使用`() {
        val credential = DeviceCredential.issue()
        registry.register("device-a", "客厅手机", DeviceCredential.hash(credential))
        registry.register("device-b", "卧室手机", DeviceCredential.hash(DeviceCredential.issue()))

        val authenticated = registry.authenticate(credential)

        assertEquals("device-a", authenticated?.id)
        assertEquals("device-a", registry.list().maxByOrNull { it.lastConnectedSeq }?.id)
        assertEquals(2, registry.list().size)
    }

    @Test
    fun `未知凭据认证失败且不影响已配对设备`() {
        val credential = DeviceCredential.issue()
        registry.register("device-a", "客厅手机", DeviceCredential.hash(credential))

        assertNull(registry.authenticate("不存在的凭据"))
        assertNull(registry.authenticate(""))
        // 外部可见行为：原来的设备仍然在，且仍能用原凭据认证。
        assertEquals(listOf("device-a"), registry.list().map { it.id })
        assertEquals("device-a", registry.authenticate(credential)?.id)
    }

    @Test
    fun `只读校验不会改变最近连接序号`() {
        val credential = DeviceCredential.issue()
        registry.register("device-a", "客厅手机", DeviceCredential.hash(credential))
        registry.register("device-b", "卧室手机", DeviceCredential.hash(DeviceCredential.issue()))
        val before = registry.list()

        val found = registry.find(credential)

        assertEquals("device-a", found?.id)
        assertEquals(before, registry.list())
    }

    @Test
    fun `被移除设备的凭据立即失效`() {
        val credential = DeviceCredential.issue()
        registry.register("device-a", "客厅手机", DeviceCredential.hash(credential))

        registry.remove("device-a")

        assertNull(registry.authenticate(credential))
        assertTrue(registry.list().isEmpty())
    }
}
