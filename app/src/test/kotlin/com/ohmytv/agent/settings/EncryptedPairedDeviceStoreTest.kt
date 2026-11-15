package com.ohmytv.agent.settings

import com.ohmytv.core.pairing.PairedDevice
import com.ohmytv.core.pairing.PairedDeviceRegistry
import com.ohmytv.core.pairing.PairedDeviceSnapshot
import com.ohmytv.core.settings.ProfileCipher
import com.ohmytv.testkit.FakeClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EncryptedPairedDeviceStoreTest {

    private val settings = SharedPreferencesProfileStoreTest.InMemorySettingsStore()
    private val store = EncryptedPairedDeviceStore(settings, ReversingCipher())

    private val snapshot = PairedDeviceSnapshot(
        devices = listOf(
            PairedDevice(
                id = "d1",
                name = "客厅手机",
                credentialHash = "hash-d1",
                lastConnectedSeq = 3,
                pairedAtMillis = 1_000,
            ),
        ),
        lastIssuedSeq = 3,
    )

    @Test
    fun `保存后可以读回设备与序号`() {
        store.save(snapshot)

        assertEquals(snapshot, store.load())
    }

    @Test
    fun `磁盘上不出现凭据哈希明文`() {
        store.save(snapshot)

        val raw = settings.getString(EncryptedPairedDeviceStore.KEY_PAIRED_DEVICES).orEmpty()
        assertTrue(raw.isNotEmpty())
        assertFalse(raw.contains("hash-d1"))
    }

    @Test
    fun `空存储返回空快照`() {
        assertEquals(PairedDeviceSnapshot(), store.load())
    }

    @Test
    fun `密文解不开时只丢弃该设备并保留序号`() {
        store.save(
            snapshot.copy(
                devices = snapshot.devices + PairedDevice(
                    id = "d2",
                    name = "卧室手机",
                    credentialHash = "hash-d2",
                    lastConnectedSeq = 4,
                    pairedAtMillis = 2_000,
                ),
                lastIssuedSeq = 4,
            ),
        )

        val afterKeyLost = EncryptedPairedDeviceStore(settings, PartiallyFailingCipher()).load()

        assertEquals(listOf("d1"), afterKeyLost.devices.map { it.id })
        assertEquals(4L, afterKeyLost.lastIssuedSeq)
    }

    @Test
    fun `损坏的 JSON 返回空快照并保留备份`() {
        settings.update(
            put = mapOf(EncryptedPairedDeviceStore.KEY_PAIRED_DEVICES to "{not-json"),
            remove = emptySet(),
        )

        assertEquals(PairedDeviceSnapshot(), store.load())
        assertEquals(
            "{not-json",
            settings.getString(EncryptedPairedDeviceStore.KEY_PAIRED_DEVICES_BACKUP),
        )
    }

    @Test
    fun `清理删除设备快照`() {
        store.save(snapshot)

        store.clear()

        assertEquals(PairedDeviceSnapshot(), store.load())
        assertNull(settings.getString(EncryptedPairedDeviceStore.KEY_PAIRED_DEVICES))
    }

    @Test
    fun `重启后从磁盘读回的序号继续递增`() {
        val clock = FakeClock(1_000)
        val registry = PairedDeviceRegistry(store, clock)
        registry.register(id = "d1", name = "客厅手机", credentialHash = "hash-d1")
        registry.register(id = "d2", name = "卧室手机", credentialHash = "hash-d2")

        val restarted = PairedDeviceRegistry(EncryptedPairedDeviceStore(settings, ReversingCipher()), clock)
        val registration = restarted.register(id = "d3", name = "书房手机", credentialHash = "hash-d3")

        assertEquals(3L, registration.device.lastConnectedSeq)
        assertEquals(listOf("d1", "d2", "d3"), restarted.list().map { it.id })
    }

    /** 可逆的假加密：前缀标记加上反转，便于断言磁盘上不含明文。 */
    internal class ReversingCipher : ProfileCipher {
        override fun encrypt(plain: String): String = MARKER + plain.reversed()

        override fun decrypt(encoded: String): String = encoded.removePrefix(MARKER).reversed()

        override fun reset() = Unit

        private companion object {
            const val MARKER = "enc:"
        }
    }

    /** 模拟单条密文损坏：只有 hash-d2 解不开。 */
    internal class PartiallyFailingCipher : ProfileCipher {
        override fun encrypt(plain: String): String = ReversingCipher().encrypt(plain)

        override fun decrypt(encoded: String): String =
            ReversingCipher().decrypt(encoded)
                .takeIf { it != "hash-d2" }
                ?: throw IllegalStateException("密文损坏")

        override fun reset() = Unit
    }
}
