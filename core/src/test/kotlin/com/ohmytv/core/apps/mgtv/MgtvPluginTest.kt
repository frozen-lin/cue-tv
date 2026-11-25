package com.ohmytv.core.apps.mgtv

import com.ohmytv.core.agent.AgentToolCall
import com.ohmytv.core.agent.DangerousActionCategory
import com.ohmytv.core.agent.DangerousActionClassifier
import com.ohmytv.core.apps.AppPluginRegistry
import com.ohmytv.core.apps.PluginCapability
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.DeviceChannel
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.SensitiveFieldRegistry
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.settings.AppPackageProvider
import com.ohmytv.core.settings.InstalledApp
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MgtvPluginTest {

    @Test
    fun `插件身份与能力由自身持有`() {
        val plugin = MgtvPlugin()
        assertEquals("mgtv", plugin.id)
        assertEquals("芒果TV", plugin.displayName)
        assertEquals(listOf("com.hunantv.license"), plugin.packageCandidates)
        assertEquals(null, plugin.searchPort)
        assertFalse(plugin.supportsDeterministicPlayback)
        assertEquals("tv", plugin.icon)
        assertEquals(
            listOf("search", "playback", "launchApp", "history"),
            plugin.capabilities.map(PluginCapability::id),
        )
    }

    @Test
    fun `指南覆盖自绘键盘与登录边界`() {
        val guide = MgtvPlugin().guide.orEmpty()
        assertTrue(guide.contains("input text 与 set_text 都无效"))
        assertTrue(guide.contains("首次点击卡片只聚焦"))
        assertTrue(guide.contains("当前清晰度需登录后播放"))
        assertTrue(MgtvPlugin().navigationHints.orEmpty().contains("按 UP 三次"))
    }

    @Test
    fun `登录凭证字段由插件脱敏`() {
        val registry = SensitiveFieldRegistry.of(MgtvPlugin().sensitiveFields)
        assertTrue(registry.redactBareFields("mgtv_token=secret").contains("[已隐藏]"))
        assertTrue(registry.redactBareFields("iflow: abc").contains("[已隐藏]"))
        assertFalse(registry.redactBareFields("片名=超级宝贝JOJO").contains("[已隐藏]"))
    }

    @Test
    fun `会员与登录文案命中插件危险语义`() {
        val semantics = MgtvPlugin().dangerousSemantics
        val vip = DangerousActionClassifier.classify(
            clickCall("0.1"),
            observationWith("新用户首月15元特惠"),
            semantics,
        )
        val login = DangerousActionClassifier.classify(
            clickCall("0.1"),
            observationWith("当前清晰度需登录后播放"),
            semantics,
        )

        assertEquals(DangerousActionCategory.PAYMENT_MEMBERSHIP, vip?.category)
        assertEquals(DangerousActionCategory.LOGIN_LOGOUT, login?.category)
    }

    @Test
    fun `包名命中时激活插件未命中时退化为通用`() {
        val registry = AppPluginRegistry(listOf(MgtvPlugin()))
        val provider = object : AppPackageProvider {
            override fun installedApp(packageName: String): InstalledApp? =
                if (packageName == "com.hunantv.license") {
                    InstalledApp(packageName, "7.1.902", 1L)
                } else {
                    null
                }
        }

        assertEquals("mgtv", registry.detectActive(provider)?.plugin?.id)
        assertEquals(null, registry.detectActive(object : AppPackageProvider {
            override fun installedApp(packageName: String): InstalledApp? = null
        }))
    }

    private fun clickCall(nodeId: String): AgentToolCall = AgentToolCall(
        name = "tap",
        arguments = buildJsonObject { put("nodeId", JsonPrimitive(nodeId)) },
    )

    private fun observationWith(text: String): Observation = Observation(
        packageName = "com.hunantv.license",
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
