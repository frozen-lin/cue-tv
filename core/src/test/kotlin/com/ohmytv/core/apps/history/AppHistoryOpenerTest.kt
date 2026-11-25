package com.ohmytv.core.apps.history

import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.UiNode
import com.ohmytv.testkit.DeviceAction
import com.ohmytv.testkit.DeviceScript
import com.ohmytv.testkit.FakeDeviceGateway
import com.ohmytv.testkit.ScriptedDeviceGateway
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val PACKAGE = "com.hunantv.license"

class AppHistoryOpenerTest {
    private val navigation = AppHistoryNavigation(
        entryLabels = listOf("历史"),
        menuKeys = listOf(Key.DPAD_UP, Key.DPAD_UP),
    )

    @Test
    fun `入口可点击且无需按键时回退点击`() = runBlocking {
        val entry = node("0.1", "历史", clickable = true)
        val device = FakeDeviceGateway(observation = observation(nodes = listOf(entry)))

        val result = AppHistoryOpener(device).open(
            observation(nodes = listOf(entry)),
            PACKAGE,
            "芒果TV",
            navigation.copy(menuKeys = emptyList()),
        )

        assertTrue(result.success, result.message)
        assertEquals("已打开芒果TV历史记录", result.message)
        val taps = device.actions.filterIsInstance<DeviceAction.Tap>()
        assertEquals(listOf("0.1"), taps.map { it.nodeId })
        assertEquals(observation(nodes = listOf(entry)), result.observation)
    }

    @Test
    fun `入口不可见时逐步按键且只确认历史节点`() = runBlocking {
        val entry = node("0.2", "历史", clickable = true)
        val device = ScriptedDeviceGateway(
            DeviceScript(
                observations = listOf(
                    observation(nodes = listOf(node("0.1", "VIP", focused = true))),
                    observation(nodes = listOf(entry)),
                    observation(nodes = listOf(node("1", "我的历史"))),
                ),
            ),
        )

        val result = AppHistoryOpener(device).open(
            initial = observation(nodes = listOf(node("0.0", "首页", focused = true))),
            packageName = PACKAGE,
            appName = "芒果TV",
            navigation = navigation,
        )

        assertTrue(result.success, result.message)
        assertEquals(
            listOf(DeviceAction.PressKey(Key.DPAD_UP, 1), DeviceAction.PressKey(Key.DPAD_UP, 1)),
            device.actions.filterIsInstance<DeviceAction.PressKey>(),
        )
        assertEquals(listOf("0.2"), device.actions.filterIsInstance<DeviceAction.Tap>().map { it.nodeId })
    }

    @Test
    fun `前台不是目标应用时先启动再导航`() = runBlocking {
        val device = FakeDeviceGateway(
            observation = observation(nodes = listOf(node("0.1", "历史", clickable = true))),
        )

        val result = AppHistoryOpener(device).open(
            initial = Observation(packageName = null),
            packageName = PACKAGE,
            appName = "芒果TV",
            navigation = navigation,
        )

        assertTrue(result.success, result.message)
        assertEquals(listOf(PACKAGE), device.actions.filterIsInstance<DeviceAction.LaunchApp>().map { it.packageName })
    }

    @Test
    fun `找不到历史入口时返回失败不误触其他菜单`() = runBlocking {
        val device = ScriptedDeviceGateway(
            DeviceScript(
                observations = listOf(
                    observation(nodes = listOf(node("0.1", "VIP", focused = true))),
                    observation(nodes = listOf(node("0.2", "搜索", focused = true))),
                ),
            ),
        )

        val result = AppHistoryOpener(device).open(
            initial = observation(nodes = listOf(node("0.0", "首页", focused = true))),
            packageName = PACKAGE,
            appName = "芒果TV",
            navigation = navigation,
        )

        assertFalse(result.success)
        assertTrue(result.message.contains("没有找到"))
        assertTrue(device.actions.filterIsInstance<DeviceAction.Tap>().isEmpty())
        assertTrue(device.actions.none { it is DeviceAction.PressKey && it.key == Key.DPAD_CENTER })
    }
    @Test
    fun `历史入口已聚焦时按确认键打开`() = runBlocking {
        val entry = node("0.1", "历史", clickable = true, focused = true)
        val device = FakeDeviceGateway(observation = observation(nodes = listOf(entry)))

        val result = AppHistoryOpener(device).open(
            observation(nodes = listOf(entry)),
            PACKAGE,
            "芒果TV",
            navigation,
        )

        assertTrue(result.success, result.message)
        assertTrue(device.actions.filterIsInstance<DeviceAction.Tap>().isEmpty())
        assertEquals(
            listOf(DeviceAction.PressKey(Key.DPAD_CENTER, 1)),
            device.actions.filterIsInstance<DeviceAction.PressKey>(),
        )
    }

    private fun observation(nodes: List<UiNode> = emptyList()) = Observation(
        packageName = PACKAGE,
        nodes = nodes,
    )

    private fun node(
        nodeId: String,
        label: String,
        clickable: Boolean = false,
        focused: Boolean = false,
    ) = UiNode(
        nodeId = nodeId,
        contentDescription = label,
        bounds = Bounds(0, 0, 100, 100),
        clickable = clickable,
        focused = focused,
    )
}
