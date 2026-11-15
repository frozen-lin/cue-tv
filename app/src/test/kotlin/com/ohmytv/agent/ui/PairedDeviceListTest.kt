package com.ohmytv.agent.ui

import com.ohmytv.core.pairing.PairedDevice
import com.ohmytv.server.AutoEvictionNotice
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PairedDeviceListTest {
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun device(
        id: String,
        name: String,
        lastConnectedSeq: Long,
        pairedAtMillis: Long = millisOf(2026, 5, 1, 20, 13),
    ): PairedDevice = PairedDevice(
        id = id,
        name = name,
        credentialHash = "hash-$id",
        lastConnectedSeq = lastConnectedSeq,
        pairedAtMillis = pairedAtMillis,
    )

    private fun millisOf(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
    ): Long = LocalDateTime.of(year, month, day, hour, minute)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()

    @Test
    fun `设备按最近连接序号倒序排列`() {
        val state = buildPairedDeviceList(
            devices = listOf(
                device("a", "客厅手机", lastConnectedSeq = 3),
                device("b", "卧室手机", lastConnectedSeq = 7),
                device("c", "书房手机", lastConnectedSeq = 5),
            ),
            autoEvictionNotice = null,
            zone = zone,
        )

        assertEquals(listOf("卧室手机", "书房手机", "客厅手机"), state.rows.map { it.displayName })
        assertEquals(listOf("b", "c", "a"), state.rows.map { it.deviceId })
    }

    @Test
    fun `设备名进入界面之前经过脱敏器`() {
        val state = buildPairedDeviceList(
            devices = listOf(device("a", "客厅手机 https://example.com/a.m3u8", lastConnectedSeq = 1)),
            autoEvictionNotice = null,
            zone = zone,
        )

        val name = state.rows.single().displayName
        assertTrue(name.contains("客厅手机"), "非敏感部分应保留：$name")
        assertTrue(name.contains("已隐藏"), "播放地址应被隐藏：$name")
    }

    @Test
    fun `配对时间按本地时区格式化`() {
        val state = buildPairedDeviceList(
            devices = listOf(device("a", "客厅手机", lastConnectedSeq = 1)),
            autoEvictionNotice = null,
            zone = zone,
        )

        assertEquals("05-01 20:13", state.rows.single().pairedAtText)
    }

    @Test
    fun `没有设备时列表为空`() {
        val state = buildPairedDeviceList(emptyList(), autoEvictionNotice = null, zone = zone)

        assertTrue(state.rows.isEmpty())
        assertTrue(state.isEmpty)
        assertNull(state.autoEvictionDeviceName)
    }

    @Test
    fun `自动淘汰记录随状态带出`() {
        val state = buildPairedDeviceList(
            devices = listOf(device("a", "客厅手机", lastConnectedSeq = 1)),
            autoEvictionNotice = AutoEvictionNotice(
                deviceName = "老手机",
                evictedAtMillis = millisOf(2026, 5, 1, 20, 13),
            ),
            zone = zone,
        )

        assertEquals("老手机", state.autoEvictionDeviceName)
    }
}
