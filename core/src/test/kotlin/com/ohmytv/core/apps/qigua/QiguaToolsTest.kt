package com.ohmytv.core.apps.qigua

import com.ohmytv.core.apps.qigua.tools.QiguaPlayTool
import com.ohmytv.core.apps.qigua.tools.QiguaSearchTool
import com.ohmytv.core.device.ActionResult
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.DeviceChannel
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.UiNode
import com.ohmytv.testkit.DeviceAction
import com.ohmytv.testkit.FakeDeviceGateway
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QiguaToolsTest {

    @Test
    fun `搜索页命中联想词时直接点选`() {
        val device = FakeDeviceGateway(observation = searchObservation())
        val tool = QiguaSearchTool(device, "com.gitvdemo.video")

        val result = kotlinx.coroutines.runBlocking {
            tool.execute(
                buildJsonObject { put("keyword", "唐朝诡事录") },
                device.observation,
            )
        }

        assertTrue(result.success)
        assertTrue(result.summary.contains("唐朝诡事录"))
        val tap = device.actions.filterIsInstance<DeviceAction.Tap>().single()
        assertEquals("guess-1", tap.nodeId)
    }

    @Test
    fun `按拼音首字母逐字母点击键盘再点联想词`() {
        val device = FakeDeviceGateway(observation = searchObservation())
        val tool = QiguaSearchTool(device, "com.gitvdemo.video")

        val result = kotlinx.coroutines.runBlocking {
            tool.execute(
                buildJsonObject {
                    put("initials", "qyn")
                    put("keyword", "唐朝诡事录")
                },
                device.observation,
            )
        }

        assertTrue(result.success)
        val tapped = device.actions.filterIsInstance<DeviceAction.Tap>().map { it.nodeId }
        assertEquals(listOf("key-q", "key-y", "key-n", "guess-1"), tapped)
    }

    @Test
    fun `启动营销浮层先按返回键关闭`() {
        val device = FakeDeviceGateway(observation = promoObservation())
        val tool = QiguaSearchTool(device, "com.gitvdemo.video")

        kotlinx.coroutines.runBlocking {
            tool.execute(buildJsonObject { put("keyword", "唐朝诡事录") }, device.observation)
        }

        val keys = device.actions.filterIsInstance<DeviceAction.PressKey>().map { it.key }
        assertEquals(com.ohmytv.core.device.Key.BACK, keys.first())
    }

    @Test
    fun `结果卡片按标题点选并起播`() {
        val device = FakeDeviceGateway(observation = resultObservation())
        val tool = QiguaPlayTool(device)

        val result = kotlinx.coroutines.runBlocking {
            tool.execute(
                buildJsonObject { put("title", "唐朝诡事录之长安") },
                device.observation,
            )
        }

        assertTrue(result.success)
        assertTrue(result.summary.contains("贴片广告"))
        val tap = device.actions.filterIsInstance<DeviceAction.Tap>().single()
        assertEquals("card-1", tap.nodeId)
    }

    @Test
    fun `点击失败时返回失败结果`() {
        val device = FakeDeviceGateway(
            observation = resultObservation(),
            failNext = ActionResult(success = false, error = "节点已过期"),
        )
        val tool = QiguaPlayTool(device)

        val result = kotlinx.coroutines.runBlocking {
            tool.execute(
                buildJsonObject { put("title", "唐朝诡事录之长安") },
                device.observation,
            )
        }

        assertTrue(!result.success)
        assertTrue(result.summary.contains("节点已过期"))
    }

    private fun searchObservation(): Observation = Observation(
        packageName = "com.gitvdemo.video",
        source = DeviceChannel.ACCESSIBILITY,
        nodes = listOf(
            UiNode(
                nodeId = "input",
                text = "长按左右键可快速移动",
                resourceId = "com.gitvdemo.video:id/epg_search_left_cursor_tv",
                bounds = Bounds(0, 0, 100, 50),
            ),
            letterNode("key-q", "q"),
            letterNode("key-y", "y"),
            letterNode("key-n", "n"),
            guessNode("guess-1", "唐朝诡事录"),
            guessNode("guess-2", "唐朝诡事录之西行"),
        ),
    )

    private fun promoObservation(): Observation = Observation(
        packageName = "com.gitvdemo.video",
        source = DeviceChannel.ACCESSIBILITY,
        nodes = listOf(
            UiNode(
                nodeId = "promo",
                text = "按【返回键】关闭",
                bounds = Bounds(0, 0, 100, 50),
            ),
        ),
    )

    private fun letterNode(nodeId: String, letter: String): UiNode = UiNode(
        nodeId = nodeId,
        text = letter,
        bounds = Bounds(0, 0, 10, 10),
        clickable = true,
    )

    private fun guessNode(nodeId: String, title: String): UiNode = UiNode(
        nodeId = nodeId,
        text = title,
        resourceId = "com.gitvdemo.video:id/search_left_guess_tv",
        bounds = Bounds(0, 0, 100, 100),
        clickable = true,
    )

    private fun resultObservation(): Observation = Observation(
        packageName = "com.gitvdemo.video",
        source = DeviceChannel.ACCESSIBILITY,
        nodes = listOf(
            UiNode(
                nodeId = "card-1",
                contentDescription = "唐朝诡事录之长安",
                bounds = Bounds(0, 0, 100, 100),
                clickable = true,
            ),
        ),
    )
}
