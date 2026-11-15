package com.ohmytv.core.pairing

import com.ohmytv.testkit.FakeClock
import com.ohmytv.testkit.InMemoryPairedDeviceStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PairedDeviceRegistryTest {

    private val store = InMemoryPairedDeviceStore()
    private val clock = FakeClock(PAIRED_AT_MILLIS)
    private val registry = PairedDeviceRegistry(store, clock)

    private fun register(id: String, name: String = "手机 $id"): PairedDeviceRegistration =
        registry.register(id = id, name = name, credentialHash = "hash-$id")

    /** 注册满上限，返回按配对顺序排列的设备 ID。 */
    private fun registerUpToLimit(): List<String> = (1..MAX_PAIRED_DEVICES).map { index ->
        "device-$index".also { register(it) }
    }

    @Test
    fun `空存储时没有已配对设备`() {
        assertTrue(registry.list().isEmpty())
    }

    @Test
    fun `注册时分配递增的连接序号与配对时间`() {
        val first = register("device-1").device
        val second = register("device-2").device

        assertEquals(1L, first.lastConnectedSeq)
        assertEquals(2L, second.lastConnectedSeq)
        assertEquals("hash-device-1", first.credentialHash)
        assertEquals(PAIRED_AT_MILLIS, first.pairedAtMillis)
        assertEquals(listOf("device-1", "device-2"), registry.list().map { it.id })
    }

    @Test
    fun `达到上限前不淘汰任何设备`() {
        val ids = (1..MAX_PAIRED_DEVICES).map { index ->
            val id = "device-$index"
            assertNull(register(id).evicted)
            id
        }

        assertEquals(ids, registry.list().map { it.id })
    }

    @Test
    fun `第 11 台设备进来时移除最久未连接的那台`() {
        val ids = registerUpToLimit()

        val registration = register("device-11")

        assertEquals(ids.first(), registration.evicted?.id)
        assertEquals(MAX_PAIRED_DEVICES, registry.list().size)
        assertTrue(registry.list().none { it.id == ids.first() })
        assertTrue(registry.list().any { it.id == "device-11" })
    }

    @Test
    fun `重复 touch 提升优先级`() {
        val ids = registerUpToLimit()

        val touched = registry.touch(ids.first())

        assertEquals(MAX_PAIRED_DEVICES.toLong() + 1, touched?.lastConnectedSeq)
        // device-1 变成最近连接，序号最小的 device-2 成为淘汰对象。
        assertEquals(ids[1], register("device-11").evicted?.id)
    }

    @Test
    fun `touch 未知设备返回 null 且不改动快照`() {
        register("device-1")
        val before = store.snapshot

        assertNull(registry.touch("missing"))

        assertEquals(before, store.snapshot)
    }

    @Test
    fun `移除后重新配对不触发淘汰且序号继续递增`() {
        val ids = registerUpToLimit()

        assertEquals(ids[2], registry.remove(ids[2])?.id)
        assertEquals(MAX_PAIRED_DEVICES - 1, registry.list().size)

        val newcomer = register("device-11")
        assertNull(newcomer.evicted)
        assertEquals(MAX_PAIRED_DEVICES, registry.list().size)

        val rePaired = register(ids[2]).device
        assertEquals(MAX_PAIRED_DEVICES.toLong() + 2, rePaired.lastConnectedSeq)
        assertEquals(MAX_PAIRED_DEVICES, registry.list().size)
        assertEquals(MAX_PAIRED_DEVICES, registry.list().distinctBy { it.id }.size)
    }

    @Test
    fun `移除不存在的设备返回 null`() {
        assertNull(registry.remove("missing"))
    }

    @Test
    fun `重启后序号继续递增且淘汰顺序不变`() {
        val ids = registerUpToLimit()
        registry.touch(ids.first())

        val restarted = PairedDeviceRegistry(store, clock)
        val registration = restarted.register(
            id = "device-11",
            name = "手机 device-11",
            credentialHash = "hash-device-11",
        )

        assertEquals(MAX_PAIRED_DEVICES.toLong() + 2, registration.device.lastConnectedSeq)
        assertEquals(ids[1], registration.evicted?.id)
    }

    @Test
    fun `时钟回拨不影响淘汰顺序`() {
        val ids = registerUpToLimit()

        clock.advanceBy(-PAIRED_AT_MILLIS)

        val registration = register("device-11")

        assertEquals(ids.first(), registration.evicted?.id)
        assertEquals(MAX_PAIRED_DEVICES.toLong() + 1, registration.device.lastConnectedSeq)
    }

    @Test
    fun `重复登记同一设备只更新凭据与序号`() {
        val ids = registerUpToLimit()

        val registration = registry.register(
            id = ids.first(),
            name = "客厅手机",
            credentialHash = "hash-new",
        )

        assertNull(registration.evicted)
        assertEquals("客厅手机", registration.device.name)
        assertEquals("hash-new", registration.device.credentialHash)
        assertEquals(MAX_PAIRED_DEVICES.toLong() + 1, registration.device.lastConnectedSeq)
        assertEquals(MAX_PAIRED_DEVICES, registry.list().size)
    }

    private companion object {
        const val PAIRED_AT_MILLIS: Long = 1_000L
    }
}
