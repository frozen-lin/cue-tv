package com.ohmytv.core.apps.ktcp

import com.ohmytv.core.agent.AgentToolCall
import com.ohmytv.core.agent.DangerousActionCategory
import com.ohmytv.core.agent.DangerousActionClassifier
import com.ohmytv.core.apps.AppPluginRegistry
import com.ohmytv.core.apps.PluginCapability
import com.ohmytv.core.apps.ktcp.tools.KtcpSearchTool
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.DeviceChannel
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.settings.AppPackageProvider
import com.ohmytv.core.settings.InstalledApp
import com.ohmytv.testkit.FakeDeviceGateway
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KtcpPluginTest {

    @Test
    fun `插件身份与能力由自身持有`() {
        val plugin = KtcpPlugin()
        assertEquals("ktcp", plugin.id)
        assertEquals("云视听极光", plugin.displayName)
        assertEquals(listOf("极光", "极光TV"), plugin.aliases)
        assertEquals(listOf("com.ktcp.video", "com.ktcp.svideo"), plugin.packageCandidates)
        assertNull(plugin.searchPort)
        assertFalse(plugin.supportsDeterministicPlayback)
        assertEquals("tv", plugin.icon)
        assertEquals(
            listOf("search", "launchApp"),
            plugin.capabilities.map(PluginCapability::id),
        )
    }

    @Test
    fun `指南覆盖自绘界面与键盘网格`() {
        val plugin = KtcpPlugin()
        val guide = plugin.guide.orEmpty()
        assertTrue(guide.contains("observe 读不到节点"))
        assertTrue(guide.contains("6 列 × 6 行"))
        assertTrue(guide.contains("media_state 恒为 UNKNOWN"))
        val hints = plugin.navigationHints.orEmpty()
        assertTrue(hints.contains("UP × 3"))
        assertTrue(hints.contains("ktcp_search"))
    }

    @Test
    fun `专属工具带插件前缀且不提供编排`() {
        val plugin = KtcpPlugin()
        val names = plugin.toolDefinitions().map { it(toolContext()).spec.name }
        assertEquals(listOf(KtcpSearchTool.NAME), names)
        assertTrue(names.all { it.startsWith("ktcp_") })
    }

    @Test
    fun `会员与登录文案命中插件危险语义`() {
        val semantics = KtcpPlugin().dangerousSemantics
        val vip = DangerousActionClassifier.classify(
            clickCall("0.1"),
            observationWith(text = "开通SVIP"),
            semantics,
        )
        val login = DangerousActionClassifier.classify(
            clickCall("0.1"),
            observationWith(text = "按0键立即登录"),
            semantics,
        )

        assertEquals(DangerousActionCategory.PAYMENT_MEMBERSHIP, vip?.category)
        assertEquals(DangerousActionCategory.LOGIN_LOGOUT, login?.category)
    }

    @Test
    fun `包名命中时激活插件未命中时退化为通用`() {
        val registry = AppPluginRegistry(listOf(KtcpPlugin()))
        val installed = object : AppPackageProvider {
            override fun installedApp(packageName: String): InstalledApp? =
                if (packageName == "com.ktcp.video") {
                    InstalledApp(packageName, "20.4.0.2013", 1L)
                } else {
                    null
                }
        }

        assertEquals("ktcp", registry.detectActive(installed)?.plugin?.id)
        assertEquals("20.4.0.2013", registry.detectActive(installed)?.versionName)
        assertNull(
            registry.detectActive(object : AppPackageProvider {
                override fun installedApp(packageName: String): InstalledApp? = null
            }),
        )
    }

    @Test
    fun `应用市场变体包名同样激活插件`() {
        val registry = AppPluginRegistry(listOf(KtcpPlugin()))
        val installed = object : AppPackageProvider {
            override fun installedApp(packageName: String): InstalledApp? =
                if (packageName == "com.ktcp.svideo") {
                    InstalledApp(packageName, "17.9.2.30009", 1L)
                } else {
                    null
                }
        }

        assertEquals("ktcp", registry.detectActive(installed)?.plugin?.id)
        assertEquals("17.9.2.30009", registry.detectActive(installed)?.versionName)
    }

    private fun clickCall(nodeId: String): AgentToolCall = AgentToolCall(
        name = "tap",
        arguments = buildJsonObject { put("nodeId", JsonPrimitive(nodeId)) },
    )

    private fun observationWith(text: String): Observation = Observation(
        packageName = "com.ktcp.video",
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

    private fun toolContext(): com.ohmytv.core.agent.tools.AgentToolContext =
        com.ohmytv.core.agent.tools.AgentToolContext(device = FakeDeviceGateway())
}
