package com.ohmytv.server

import com.ohmytv.core.apps.mgtv.MgtvPlugin
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.UiNode
import com.ohmytv.server.commands.PluginHistoryCommandHandler
import com.ohmytv.testkit.FakeClock
import com.ohmytv.testkit.FakeDeviceGateway
import com.ohmytv.testkit.DeviceAction
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PluginHistoryCommandTest {
    private val packageName = "com.hunantv.license"

    @Test
    fun `按插件标识打开已安装应用的历史页`() = runTest {
        val device = FakeDeviceGateway(
            observation = Observation(
                packageName = packageName,
                nodes = listOf(
                    UiNode(
                        nodeId = "0.2",
                        contentDescription = "历史",
                        bounds = Bounds(0, 0, 100, 100),
                        clickable = true,
                    ),
                ),
            ),
        )
        val controller = TvAgentController(
            clock = FakeClock(),
            config = TvAgentConfig(targetPackageName = packageName),
            deviceGateway = device,
            activeAppPlugin = MgtvPlugin(),
        )

        val result = PluginHistoryCommandHandler(controller, controller.config).open("mgtv")

        assertTrue(result.success, result.message)
        assertEquals("已打开芒果TV历史记录", result.message)
        assertEquals(1, device.actions.filterIsInstance<DeviceAction.Tap>().size)
    }

    @Test
    fun `未知插件与未安装插件返回失败`() = runTest {
        val controller = TvAgentController(
            clock = FakeClock(),
            config = TvAgentConfig(targetPackageName = packageName),
            activeAppPlugin = MgtvPlugin(),
        )
        val handler = PluginHistoryCommandHandler(controller, controller.config)

        assertFalse(handler.open("unknown").success)
        assertFalse(handler.open("xiaodianshi").success)
    }
}
