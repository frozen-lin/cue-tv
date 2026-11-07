package com.ohmytv.core.agent

import com.ohmytv.core.device.ActionResult
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PopupClassifierTest {

    @Test
    fun `广告弹窗识别关闭按钮`() {
        val page = observation(
            node("0.0", text = "广告"),
            node("0.1", text = "关闭", clickable = true),
        )

        val match = PopupClassifier.classify(page)

        assertNotNull(match)
        assertEquals(PopupKind.ADVERTISEMENT, match.kind)
        assertTrue(match.canClose)
        assertEquals("0.1", match.closeNode?.nodeId)
        assertEquals("关闭", match.closeText)
    }

    @Test
    fun `更新弹窗识别暂不更新`() {
        val page = observation(
            node("0.0", text = "发现新版本"),
            node("0.1", text = "立即更新", clickable = true),
            node("0.2", text = "暂不更新", clickable = true),
        )

        val match = PopupClassifier.classify(page)

        assertEquals(PopupKind.UPDATE, match?.kind)
        assertEquals("0.2", match?.closeNode?.nodeId)
        assertEquals("暂不更新", match?.closeText)
    }

    @Test
    fun `评分弹窗识别以后再说`() {
        val page = observation(
            node("0.0", text = "给个好评"),
            node("0.1", text = "以后再说", clickable = true),
        )

        val match = PopupClassifier.classify(page)

        assertEquals(PopupKind.RATING, match?.kind)
        assertEquals("以后再说", match?.closeText)
    }

    @Test
    fun `只有安装或立即更新按钮时不允许自动关闭`() {
        val page = observation(
            node("0.0", text = "发现新版本"),
            node("0.1", text = "立即更新", clickable = true),
            node("0.2", text = "安装", clickable = true),
        )

        val match = PopupClassifier.classify(page)

        assertEquals(PopupKind.UPDATE, match?.kind)
        assertFalse(match?.canClose ?: true)
        assertNull(match?.closeNode)
    }

    @Test
    fun `同时存在危险按钮和白名单按钮时只选择白名单`() {
        val page = observation(
            node("0.0", text = "广告推广"),
            node("0.1", text = "立即购买", clickable = true),
            node("0.2", text = "跳过", clickable = true),
        )

        val match = PopupClassifier.classify(page)

        assertEquals("0.2", match?.closeNode?.nodeId)
        assertEquals("跳过", match?.closeText)
    }

    @Test
    fun `详情页评分和取消按钮不会被当成评分弹窗`() {
        val page = observation(
            node("0.0", text = "评分 8.5"),
            node("0.1", text = "取消", clickable = true),
        )

        assertNull(PopupClassifier.classify(page))
    }

    @Test
    fun `普通页面的取消按钮不会被当成弹窗`() {
        val page = observation(
            node("0.0", text = "首页"),
            node("0.1", text = "取消", clickable = true),
        )

        assertNull(PopupClassifier.classify(page))
    }

    @Test
    fun `广告弹窗关闭后重新观测并记录关闭结果`() = runTest {
        val popup = observation(
            node("0.0", text = "广告"),
            node("0.1", text = "关闭", clickable = true),
        )
        val after = observation(node("0.0", text = "播放页"))
        val device = StubDevice(observation = popup)
        device.enqueueObservations(after)

        val result = PopupCloser(device).closeIfPresent(popup)

        assertTrue(result.attempted)
        assertTrue(result.closed)
        assertTrue(device.actions.contains("tap:0.1"))
        assertEquals("播放页", result.observation?.nodes?.firstOrNull()?.text)
        assertTrue(result.summary.contains("关闭"))
    }

    @Test
    fun `点击关闭失败时不声称已关闭`() = runTest {
        val popup = observation(
            node("0.0", text = "广告"),
            node("0.1", text = "关闭", clickable = true),
        )
        val device = StubDevice(
            observation = popup,
            actionResult = ActionResult(success = false, error = "点击失败"),
        )

        val result = PopupCloser(device).closeIfPresent(popup)

        assertTrue(result.attempted)
        assertFalse(result.closed)
        assertTrue(result.summary.contains("失败"))
    }

    @Test
    fun `无法安全关闭时不执行任何设备动作`() = runTest {
        val popup = observation(
            node("0.0", text = "发现新版本"),
            node("0.1", text = "立即更新", clickable = true),
        )
        val device = StubDevice(observation = popup)

        val result = PopupCloser(device).closeIfPresent(popup)

        assertFalse(result.attempted)
        assertFalse(result.closed)
        assertTrue(device.actions.none { it.startsWith("tap:") })
    }

    @Test
    fun `没有弹窗时不产生设备动作`() = runTest {
        val page = observation(node("0.0", text = "播放页"))
        val device = StubDevice(observation = page)

        val result = PopupCloser(device).closeIfPresent(page)

        assertFalse(result.attempted)
        assertNull(result.match)
        assertTrue(device.actions.isEmpty())
    }
}
