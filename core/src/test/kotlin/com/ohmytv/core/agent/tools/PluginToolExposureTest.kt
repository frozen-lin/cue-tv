package com.ohmytv.core.agent.tools

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.AgentTools
import com.ohmytv.core.agent.StubDevice
import com.ohmytv.core.agent.node
import com.ohmytv.core.agent.observation
import com.ohmytv.core.agent.toolCall
import com.ohmytv.core.apps.TvAppPlugin
import com.ohmytv.core.apps.mgtv.MgtvPlugin
import com.ohmytv.core.apps.qigua.QiguaPlugin
import com.ohmytv.core.apps.tvbox.TvBoxPlugin
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PluginToolExposureTest {

    private class FakePluginTool : AgentTool {
        override val name: String = "fake_action"
        override val spec: LlmTool = agentToolSpec("fake_action", "假插件工具") { }

        override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult =
            AgentToolResult(name, success = true, summary = "假插件执行成功")
    }

    private class FakePlugin(
        override val guide: String? = "这是假应用的操作指南",
        override val id: String = "fake",
        override val displayName: String = "假应用",
        override val packageCandidates: List<String> = listOf("com.fake"),
    ) : TvAppPlugin {

        override fun toolDefinitions(): List<(AgentToolContext) -> AgentToolDefinition> =
            listOf { AgentToolDefinition(FakePluginTool().spec) { FakePluginTool() } }
    }

    private fun context(
        plugin: TvAppPlugin?,
        device: StubDevice = StubDevice(),
    ) = AgentToolContext(
        device = device,
        activePlugin = plugin,
    )

    @Test
    fun `激活插件的工具出现在 Schema 与执行注册表`() = runTest {
        val context = context(FakePlugin())
        val specs = AgentToolCatalog.specsFor(context).map { it.name }

        assertTrue("fake_action" in specs)
        // 通用工具仍然可用
        assertTrue("observe" in specs)
        assertTrue("tap" in specs)
        assertTrue("app_guide" in specs)
        // 无激活插件贡献播放工具时，不回退到影视仓工具
        assertFalse("search" in specs)

        val registry = AgentToolRegistry.create(context)
        val result = registry.execute(toolCall("fake_action"), observation())
        assertTrue(result.success)
        assertEquals("假插件执行成功", result.summary)
    }

    @Test
    fun `未激活插件时只有通用工具`() {
        val specs = AgentToolCatalog.specsFor(context(null)).map { it.name }

        assertTrue("observe" in specs)
        assertTrue("app_guide" in specs)
        assertFalse("fake_action" in specs)
        // 未激活插件时影视仓工具不暴露
        assertFalse("search" in specs)
        assertFalse("play" in specs)
    }

    @Test
    fun `app_guide 返回激活插件的知识文档`() = runTest {
        val registry = AgentToolRegistry.create(
            context(FakePlugin(), StubDevice(foregroundPackageValue = "com.fake")),
        )
        val result = registry.execute(toolCall("app_guide"), observation())

        assertTrue(result.success)
        assertEquals("这是假应用的操作指南", result.summary)
    }

    @Test
    fun `app_guide 在无激活插件时返回结构化说明`() = runTest {
        val registry = AgentToolRegistry.create(context(null))
        val result = registry.execute(toolCall("app_guide"), observation())

        assertFalse(result.success)
        assertTrue(result.summary.contains("没有已激活的应用插件"))
    }

    @Test
    fun `前台不是插件应用时不暴露插件工具`() {
        val tools = AgentTools(
            device = StubDevice(),
            activePlugin = FakePlugin(),
        )
        val otherApp = observation(node("0.0", text = "首页")).copy(
            packageName = "com.other.app",
        )

        val names = tools.specs(otherApp).map { it.name }

        assertFalse("fake_action" in names)
        assertTrue("observe" in names)
    }

    @Test
    fun `前台不是插件应用时拒绝执行插件工具`() = runTest {
        val tools = AgentTools(
            device = StubDevice(),
            activePlugin = FakePlugin(),
        )
        val otherApp = observation(node("0.0", text = "首页")).copy(
            packageName = "com.other.app",
        )

        val result = tools.execute(toolCall("fake_action"), otherApp)

        assertFalse(result.success)
        assertTrue(result.summary.contains("不是假应用"))
    }

    @Test
    fun `app_guide 按前台应用选择对应插件的知识`() = runTest {
        val tvbox = FakePlugin()
        val bili = FakePlugin(
            id = "xiaodianshi",
            packageCandidates = listOf("com.xiaodianshi.tv.yst"),
            displayName = "云视听小电视",
            guide = "小电视操作指南",
        )
        val device = StubDevice(foregroundPackageValue = "com.xiaodianshi.tv.yst")
        val registry = AgentToolRegistry.create(
            AgentToolContext(
                device = device,
                activePlugin = tvbox,
                activePlugins = listOf(tvbox, bili),
            ),
        )

        val result = registry.execute(toolCall("app_guide"), observation())

        assertEquals("小电视操作指南", result.summary)
    }

    @Test
    fun `app_guide 在前台是其他应用时返回通用说明`() = runTest {
        val device = StubDevice(foregroundPackageValue = "com.other.app")
        val registry = AgentToolRegistry.create(context(FakePlugin(), device))
        val result = registry.execute(toolCall("app_guide"), observation())

        assertTrue(result.success)
        assertTrue(result.summary.contains("不在已支持的应用内"))
        assertTrue(result.summary.contains("通用界面"))
    }

    @Test
    fun `app_guide 在插件无知识文档时返回通用说明`() = runTest {
        val registry = AgentToolRegistry.create(context(FakePlugin(guide = null)))
        val result = registry.execute(toolCall("app_guide"), observation())

        assertTrue(result.success)
        assertTrue(result.summary.contains("没有专属操作指南"))
    }
    @Test
    fun `三个自有工具插件贡献历史工具`() {
        val plugins = listOf(TvBoxPlugin(), MgtvPlugin(), QiguaPlugin())
        val names = plugins.flatMap { plugin ->
            AgentToolCatalog.specsFor(context(plugin)).map { it.name }
        }

        assertTrue("tvbox_history" in names)
        assertTrue("mgtv_history" in names)
        assertTrue("qigua_history" in names)
    }
}
