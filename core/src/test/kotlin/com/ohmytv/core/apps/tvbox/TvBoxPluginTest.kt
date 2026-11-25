package com.ohmytv.core.apps.tvbox

import com.ohmytv.core.apps.PluginCapability
import com.ohmytv.core.apps.TvAppPlugin
import com.ohmytv.core.device.SensitiveFieldRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TvBoxPluginTest {

    @Test
    fun `包名候选与搜索端口由插件自持`() {
        val plugin = TvBoxPlugin()

        assertEquals(
            listOf("com.huawei.himovceie", "com.github.tvbox.osc", "com.fongmi.android.tv"),
            plugin.packageCandidates,
        )
        assertEquals(9978, plugin.searchPort)
        assertTrue(plugin.supportsDeterministicPlayback)
    }

    @Test
    fun `未声明搜索能力时端口为空`() {
        val plugin = object : TvAppPlugin {
            override val id: String = "generic"
            override val displayName: String = "通用应用"
            override val packageCandidates: List<String> = listOf("com.example.app")
        }

        assertNull(plugin.searchPort)
        assertEquals(emptyList(), plugin.capabilities)
        assertNull(plugin.icon)
    }

    @Test
    fun `敏感字段、能力与图标由插件自持`() {
        val plugin = TvBoxPlugin()

        val registry = SensitiveFieldRegistry.of(plugin.sensitiveFields)
        assertTrue(registry.matchesResourceId("com.huawei.himovceie:id/tvPlayUrl"))
        assertFalse(registry.matchesResourceId("com.huawei.himovceie:id/tvName"))
        assertTrue(registry.redactBareFields("tvPlayUrl=secret").contains("[已隐藏]"))
        assertEquals(
            listOf("search", "playback", "switchSource", "launchApp", "history"),
            plugin.capabilities.map { it.id },
        )
        assertEquals("tv", plugin.icon)
    }

    @Test
    fun `操作指南说明黑屏不自动换源`() {
        val guide = TvBoxPlugin().guide

        assertTrue(guide.contains("黑屏不自动换源"), "操作指南应说明黑屏不自动换源，实际：$guide")
        assertFalse(guide.contains("黑屏会自动换源"), "操作指南不应再声称黑屏会自动换源")
    }
}
