package com.ohmytv.server

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalCancelEntryTest {

    @Test
    fun `没有设备任务时取消入口不出现`() {
        val entry = buildLocalCancelEntry(owner = null)

        assertFalse(entry.visible)
    }

    @Test
    fun `有设备任务时取消入口带上占用设备名与任务类型`() {
        val agent = buildLocalCancelEntry(DeviceTaskOwner(DeviceTaskKind.AGENT, "客厅手机"))
        val playback = buildLocalCancelEntry(DeviceTaskOwner(DeviceTaskKind.PLAY, "卧室手机"))

        assertTrue(agent.visible)
        assertEquals("取消「客厅手机」的 Agent 任务", agent.label)
        assertTrue(playback.visible)
        assertEquals("取消「卧室手机」的播放任务", playback.label)
    }

    @Test
    fun `占用设备已不在登记簿时退回通用文案`() {
        val entry = buildLocalCancelEntry(DeviceTaskOwner(DeviceTaskKind.AGENT, deviceName = null))

        assertTrue(entry.visible)
        assertEquals("取消当前任务", entry.label)
    }
}
