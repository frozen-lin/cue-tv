package com.ohmytv.core.agent.tools.device

import com.ohmytv.core.agent.StubDevice
import com.ohmytv.core.device.ActionResult
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SetVolumeToolTest {

    private fun arguments(level: Int) = buildJsonObject { put("level", level) }

    @Test
    fun `把音量百分比传给设备并回读媒体状态`() = runTest {
        val device = StubDevice(
            mediaState = MediaState(playbackState = PlaybackState.PLAYING, volume = 30),
        )

        val result = SetVolumeTool(device).execute(arguments(30), Observation())

        assertTrue(result.success)
        assertEquals(listOf(30), device.volumeLevels)
        assertEquals(30, result.mediaState?.volume)
    }

    @Test
    fun `超出百分比范围时拒绝执行`() = runTest {
        val device = StubDevice()

        val result = SetVolumeTool(device).execute(arguments(101), Observation())

        assertFalse(result.success)
        assertTrue(device.volumeLevels.isEmpty())
    }

    @Test
    fun `设备不支持精确音量时返回结构化失败`() = runTest {
        val device = StubDevice(
            volumeResult = ActionResult(
                success = false,
                unsupported = true,
                reason = "当前控制通道不支持精确设置音量",
            ),
        )

        val result = SetVolumeTool(device).execute(arguments(20), Observation())

        assertFalse(result.success)
        assertTrue(result.summary.contains("不支持"))
    }
}
