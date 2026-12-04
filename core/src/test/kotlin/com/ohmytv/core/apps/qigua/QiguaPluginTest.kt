package com.ohmytv.core.apps.qigua

import com.ohmytv.core.agent.AgentToolCall
import com.ohmytv.core.agent.DangerousActionCategory
import com.ohmytv.core.agent.DangerousActionClassifier
import com.ohmytv.core.apps.PluginCapability
import com.ohmytv.core.apps.AppPluginRegistry
import com.ohmytv.core.settings.AppPackageProvider
import com.ohmytv.core.settings.InstalledApp
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.SensitiveFieldRegistry
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.device.DeviceChannel
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class QiguaPluginTest {

    @Test
    fun `插件身份与能力由自身持有`() {
        val plugin = QiguaPlugin()
        assertEquals("qigua", plugin.id)
        assertEquals("银河奇异果", plugin.displayName)
        assertEquals(listOf("爱奇艺"), plugin.aliases)
        assertEquals(listOf("com.gitvdemo.video"), plugin.packageCandidates)
        assertEquals(null, plugin.searchPort)
        assertFalse(plugin.supportsDeterministicPlayback)
        assertEquals("tv", plugin.icon)
        assertEquals(
            listOf("search", "playback", "launchApp", "history"),
            plugin.capabilities.map(PluginCapability::id),
        )
    }

    @Test
    fun `指南覆盖自绘键盘与广告等待`() {
        val plugin = QiguaPlugin()
        val guide = plugin.guide.orEmpty()
        assertTrue(guide.contains("set_text 与 input text 都无效"))
        assertTrue(guide.contains("广告结束才进入正片"))
        assertTrue(guide.contains("按【返回键】关闭"))
        assertTrue(guide.contains("media_state 恒为 UNKNOWN"))
        assertTrue(plugin.navigationHints.orEmpty().contains("拼音首字母"))
    }

    @Test
    fun `历史入口从首页向上一次即可命中`() {
        val navigation = QiguaPlugin().historyNavigation
        assertEquals(listOf("观看历史", "历史"), navigation.entryLabels)
        assertEquals(listOf(com.ohmytv.core.device.Key.DPAD_UP), navigation.menuKeys)
    }

    @Test
    fun `登录凭证字段由插件脱敏`() {
        val registry = SensitiveFieldRegistry.of(QiguaPlugin().sensitiveFields)
        assertTrue(registry.redactBareFields("qiyi_token=secret").contains("[已隐藏]"))
        assertTrue(registry.redactBareFields("cookie: sid=abc").contains("[已隐藏]"))
        assertFalse(registry.redactBareFields("片名=唐朝诡事录").contains("[已隐藏]"))
    }

    @Test
    fun `会员与登录文案命中插件危险语义`() {
        val semantics = QiguaPlugin().dangerousSemantics
        val vip = DangerousActionClassifier.classify(
            clickCall("0.1"),
            observationWith(text = "扫码购买会员"),
            semantics,
        )
        val login = DangerousActionClassifier.classify(
            clickCall("0.1"),
            observationWith(text = "立即登录"),
            semantics,
        )

        assertEquals(DangerousActionCategory.PAYMENT_MEMBERSHIP, vip?.category)
        assertEquals(DangerousActionCategory.LOGIN_LOGOUT, login?.category)
    }

    @Test
    fun `包名命中时激活插件未命中时退化为通用`() {
        val registry = AppPluginRegistry(listOf(QiguaPlugin()))
        val installed = object : AppPackageProvider {
            override fun installedApp(packageName: String): InstalledApp? =
                if (packageName == "com.gitvdemo.video") {
                    InstalledApp(packageName, "16.11.0", 1L)
                } else {
                    null
                }
        }
        val active = registry.detectActive(installed)

        assertEquals("qigua", active?.plugin?.id)
        assertEquals("16.11.0", active?.versionName)
        assertEquals(null, registry.detectActive(object : AppPackageProvider {
            override fun installedApp(packageName: String): InstalledApp? = null
        }))
    }

    private fun clickCall(nodeId: String): AgentToolCall = AgentToolCall(
        name = "tap",
        arguments = buildJsonObject { put("nodeId", JsonPrimitive(nodeId)) },
    )

    private fun observationWith(text: String): Observation = Observation(
        packageName = "com.gitvdemo.video",
        source = DeviceChannel.ACCESSIBILITY,
        nodes = listOf(
            UiNode(
                nodeId = "0.1",
                text = text,
                bounds = Bounds(0, 0, 100, 100),
                clickable = true,
            ),
        ),
    )
}
