package com.ohmytv.core.apps.ktcp

import com.ohmytv.core.apps.ktcp.tools.KtcpSearchTool
import com.ohmytv.core.device.DeviceChannel
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.Observation
import com.ohmytv.testkit.DeviceAction
import com.ohmytv.testkit.FakeDeviceGateway
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KtcpSearchToolTest {

    @Test
    fun `按拼音首字母在 6 乘 6 键盘上定位并确认`() {
        val device = FakeDeviceGateway(observation = searchObservation())
        val tool = KtcpSearchTool(device, "com.ktcp.video")

        val result = runBlocking {
            tool.execute(buildJsonObject { put("initials", "qyn") }, device.observation)
        }

        assertTrue(result.success)
        val keys = device.actions.filterIsInstance<DeviceAction.PressKey>().map { it.key }
        assertEquals(
            listOf(
                Key.DPAD_RIGHT, Key.DPAD_RIGHT, Key.DPAD_CENTER,
                Key.DPAD_LEFT, Key.DPAD_LEFT, Key.DPAD_LEFT, Key.DPAD_LEFT,
                Key.DPAD_DOWN, Key.DPAD_DOWN, Key.DPAD_CENTER,
                Key.DPAD_RIGHT, Key.DPAD_UP, Key.DPAD_UP, Key.DPAD_CENTER,
            ),
            keys,
        )
    }

    @Test
    fun `大写字母按小写处理`() {
        val device = FakeDeviceGateway(observation = searchObservation())
        val tool = KtcpSearchTool(device, "com.ktcp.video")

        val result = runBlocking {
            tool.execute(buildJsonObject { put("initials", "Q") }, device.observation)
        }

        assertTrue(result.success)
        assertEquals(
            listOf(Key.DPAD_RIGHT, Key.DPAD_RIGHT, Key.DPAD_CENTER),
            device.actions.filterIsInstance<DeviceAction.PressKey>().map { it.key },
        )
    }

    @Test
    fun `不在云视听极光时不注入按键`() {
        val device = FakeDeviceGateway(observation = Observation(packageName = "com.gitvdemo.video"))
        val tool = KtcpSearchTool(device, "com.ktcp.video")

        val result = runBlocking {
            tool.execute(buildJsonObject { put("initials", "q") }, device.observation)
        }

        assertFalse(result.success)
        assertTrue(result.summary.contains("云视听极光"))
        assertTrue(device.actions.isEmpty())
    }

    @Test
    fun `不支持的字符直接失败`() {
        val device = FakeDeviceGateway(observation = searchObservation())
        val tool = KtcpSearchTool(device, "com.ktcp.video")

        val result = runBlocking {
            tool.execute(buildJsonObject { put("initials", "庆余年") }, device.observation)
        }

        assertFalse(result.success)
        assertTrue(device.actions.isEmpty())
    }

    private fun searchObservation(): Observation = Observation(
        packageName = "com.ktcp.video",
        source = DeviceChannel.ACCESSIBILITY,
    )
}
