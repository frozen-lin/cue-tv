package com.ohmytv.core.cache

import com.ohmytv.core.agent.node
import com.ohmytv.core.agent.observation
import com.ohmytv.core.device.ScreenSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class UiFingerprintTest {

    private val screen = ScreenSize(1920, 1080)

    @Test
    fun `相同观测和屏幕尺寸得到相同指纹`() {
        val page = observation(
            node("0.0", text = "首页", resourceId = "id/home", focused = true),
            node("0.1", text = "搜索", resourceId = "id/search"),
        )

        assertEquals(
            UiFingerprint.compute(page, screen),
            UiFingerprint.compute(page, screen),
        )
    }

    @Test
    fun `resource-id 变化导致指纹变化`() {
        val first = observation(node("0.0", text = "首页", resourceId = "id/home"))
        val second = observation(node("0.0", text = "首页", resourceId = "id/home_v2"))

        assertNotEquals(
            UiFingerprint.compute(first, screen),
            UiFingerprint.compute(second, screen),
        )
    }

    @Test
    fun `焦点变化导致指纹变化`() {
        val first = observation(node("0.0", text = "首页", resourceId = "id/home", focused = false))
        val second = observation(node("0.0", text = "首页", resourceId = "id/home", focused = true))

        assertNotEquals(
            UiFingerprint.compute(first, screen),
            UiFingerprint.compute(second, screen),
        )
    }

    @Test
    fun `屏幕尺寸变化导致指纹变化`() {
        val page = observation(node("0.0", text = "首页", resourceId = "id/home"))

        assertNotEquals(
            UiFingerprint.compute(page, ScreenSize(1920, 1080)),
            UiFingerprint.compute(page, ScreenSize(1280, 720)),
        )
    }

    @Test
    fun `环境包含插件包名版本和屏幕信息`() {
        val page = observation(node("0.0", text = "首页", resourceId = "id/home"))

        val environment = UiFingerprint.environment(
            observation = page,
            screenSize = screen,
            targetPackageName = "com.huawei.himovceie",
            targetAppVersion = "5.0.46",
            pluginId = "tvbox",
        )

        assertEquals("tvbox", environment.pluginId)
        assertEquals("com.huawei.himovceie", environment.targetPackageName)
        assertEquals("5.0.46", environment.targetAppVersion)
        assertEquals(1920, environment.screenWidth)
        assertEquals(1080, environment.screenHeight)
        assertTrue(environment.uiFingerprint!!.isNotBlank())
    }

    @Test
    fun `插件 id 不同时环境不匹配`() {
        val page = observation(node("0.0", text = "首页", resourceId = "id/home"))

        val tvbox = UiFingerprint.environment(
            observation = page,
            screenSize = screen,
            targetPackageName = "com.huawei.himovceie",
            targetAppVersion = "5.0.46",
            pluginId = "tvbox",
        )
        val otherPlugin = tvbox.copy(pluginId = "iqiyi")
        val noPlugin = tvbox.copy(pluginId = null)

        assertTrue(tvbox.matches(tvbox))
        assertTrue(!tvbox.matches(otherPlugin))
        // 旧缓存没有插件 id，新增插件 id 后必须自动失效。
        assertTrue(!tvbox.matches(noPlugin))
        assertTrue(!noPlugin.matches(tvbox))
    }
}
