package com.ohmytv.core.pairing

import com.ohmytv.testkit.FakeClock
import com.ohmytv.testkit.InMemoryPairedDeviceStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PairedDeviceAuthenticationTest {
    private val clock = FakeClock()
    private val store = InMemoryPairedDeviceStore()
    private val registry = PairedDeviceRegistry(store, clock)

    @Test
    fun `长期凭据为 32 字节随机数的 Base64URL 无填充编码`() {
        val first = DeviceCredential.issue()
        val second = DeviceCredential.issue()

        assertEquals(43, first.length)
        assertNotEquals(first, second)
        // 服务端只保存摘要，摘要本身不可逆推明文。
        assertNotEquals(first, DeviceCredential.hash(first))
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
        assertEquals(1, registry.list().size)
        assertTrue(registry.list().single().credentialHash == DeviceCredential.hash(credential))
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
