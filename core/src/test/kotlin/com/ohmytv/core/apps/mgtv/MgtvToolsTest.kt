package com.ohmytv.core.apps.mgtv

import com.ohmytv.core.apps.mgtv.tools.MgtvPlayTool
import com.ohmytv.core.apps.mgtv.tools.MgtvSearchTool
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.DeviceChannel
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.UiNode
import com.ohmytv.testkit.DeviceAction
import com.ohmytv.testkit.DeviceScript
import com.ohmytv.testkit.ScriptedDeviceGateway
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MgtvToolsTest {

    @Test
    fun `搜索工具按字母序列逐键输入`() {
        val device = ScriptedDeviceGateway(
            DeviceScript(
                observations = listOf(
                    keyboardObservation("A"),
                    keyboardObservation("B"),
                    keyboardObservation("B"),
                ),
            ),
        )
        val tool = MgtvSearchTool(device, "com.hunantv.license")

        val result = runBlocking {
            tool.execute(
                buildJsonObject { put("letters", "ab") },
                menuObservation(),
            )
        }

        assertTrue(result.success, result.summary)
        assertTrue(result.summary.contains("AB"))
        val taps = device.actions.filterIsInstance<DeviceAction.Tap>()
        assertEquals(listOf("menu-search", "key-A", "key-B"), taps.map { it.nodeId })
    }

    @Test
    fun `结果卡片首次聚焦后再次确认打开详情`() {
        val device = ScriptedDeviceGateway(
            DeviceScript(
                observations = listOf(resultObservation(), resultObservation(), detailObservation()),
            ),
        )
        val tool = MgtvPlayTool(device)

        val result = runBlocking {
            tool.execute(
                buildJsonObject { put("title", "超级宝贝JOJO") },
                resultObservation(),
            )
        }

        assertTrue(result.success, result.summary)
        assertTrue(result.summary.contains("贴片广告"))
        assertEquals(2, device.actions.filterIsInstance<DeviceAction.Tap>().size)
    }

    @Test
    fun `首次点击已打开详情时不再重复点击`() {
        val device = ScriptedDeviceGateway(
            DeviceScript(observations = listOf(detailObservation())),
        )
        val tool = MgtvPlayTool(device)

        val result = runBlocking {
            tool.execute(
                buildJsonObject { put("title", "超级宝贝JOJO") },
                resultObservation(),
            )
        }

        assertTrue(result.success, result.summary)
        assertEquals(1, device.actions.filterIsInstance<DeviceAction.Tap>().size)
    }

    private fun menuObservation(): Observation = Observation(
        packageName = "com.hunantv.license",
        source = DeviceChannel.ACCESSIBILITY,
        nodes = listOf(
            UiNode(
                nodeId = "menu-search",
                contentDescription = "搜索",
                bounds = Bounds(32, 120, 233, 180),
                clickable = true,
                focused = true,
            ),
        ),
    )

    private fun keyboardObservation(focusedKey: String): Observation = Observation(
        packageName = "com.hunantv.license",
        source = DeviceChannel.ACCESSIBILITY,
        nodes = listOf("A", "B").map { letter ->
            UiNode(
                nodeId = "key-$letter",
                text = letter,
                bounds = Bounds(0, 0, 100, 100),
                clickable = true,
                focused = letter == focusedKey,
            )
        },
    )

    private fun resultObservation(): Observation = Observation(
        packageName = "com.hunantv.license",
        source = DeviceChannel.ACCESSIBILITY,
        nodes = listOf(
            UiNode(
                nodeId = "card-1",
                contentDescription = "超级宝贝JOJO",
                bounds = Bounds(100, 100, 300, 300),
                clickable = true,
            ),
        ),
    )

    private fun detailObservation(): Observation = Observation(
        packageName = "com.hunantv.license",
        source = DeviceChannel.ACCESSIBILITY,
        nodes = listOf(
            UiNode(
                nodeId = "detail-root",
                bounds = Bounds(0, 0, 1920, 1080),
                focused = true,
            ),
        ),
    )
}
