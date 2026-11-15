package com.ohmytv.core.agent.tools.task

import com.ohmytv.core.agent.AgentTerminal
import com.ohmytv.core.agent.StubDevice
import com.ohmytv.core.agent.tools.LaunchTracker
import com.ohmytv.core.device.Observation
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class FinishToolTest {

    private fun tool(
        device: StubDevice,
        tracker: LaunchTracker,
    ): FinishTool = FinishTool(
        lastPlayback = { null },
        device = device,
        launches = tracker,
    )

    @Test
    fun `最后一步启动应用但前台不符时拒绝宣告成功`() = runTest {
        val device = StubDevice(foregroundPackageValue = "com.huawei.himovceie")
        val tracker = LaunchTracker().apply { record("com.ktcp.video") }

        val result = tool(device, tracker).execute(
            buildJsonObject {
                put("success", true)
                put("summary", "已打开云视听")
            },
            Observation(),
        )

        assertFalse(result.success)
        assertTrue(result.summary.contains("com.huawei.himovceie"))
        val terminal = assertIs<AgentTerminal.Finish>(result.terminal)
        assertFalse(terminal.success)
    }

    @Test
    fun `前台与启动目标一致时保持成功`() = runTest {
        val device = StubDevice(foregroundPackageValue = "com.ktcp.video")
        val tracker = LaunchTracker().apply { record("com.ktcp.video") }

        val result = tool(device, tracker).execute(
            buildJsonObject {
                put("success", true)
                put("summary", "已打开云视听")
            },
            Observation(),
        )

        assertTrue(result.success)
        val terminal = assertIs<AgentTerminal.Finish>(result.terminal)
        assertEquals("已打开云视听", terminal.summary)
    }

    @Test
    fun `没有启动记录时按原样结束`() = runTest {
        val device = StubDevice(foregroundPackageValue = "com.huawei.himovceie")

        val result = tool(device, LaunchTracker()).execute(
            buildJsonObject {
                put("success", true)
                put("summary", "播放完成")
            },
            Observation(),
        )

        assertTrue(result.success)
        assertEquals("播放完成", result.summary)
    }
}
