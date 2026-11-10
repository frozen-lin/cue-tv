package com.ohmytv.core.agent.tools

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.AgentToolSchema
import com.ohmytv.core.agent.StubDevice
import com.ohmytv.core.agent.observation
import com.ohmytv.core.agent.toolCall
import com.ohmytv.core.apps.tvbox.TvBoxPlugin
import com.ohmytv.core.device.Observation
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AgentToolCatalogTest {

    @Test
    fun `通用工具目录与 Schema 保持一致`() {
        assertEquals(AgentToolCatalog.commonSpecs, AgentToolSchema.tools)
        assertEquals(
            AgentToolCatalog.commonSpecs.map { it.name },
            AgentToolSchema.tools.map { it.name },
        )
    }

    @Test
    fun `每个规格都有同名实现`() {
        val context = AgentToolContext(device = StubDevice(), activePlugin = TvBoxPlugin())
        val tools = AgentToolCatalog.instantiate(context).associateBy { it.name }
        val specs = AgentToolCatalog.specsFor(context)

        specs.forEach { spec ->
            val tool = tools[spec.name]
            assertNotNull(tool, "缺少工具实现 ${spec.name}")
            assertEquals(spec, tool.spec)
        }
        assertEquals(specs.map { it.name }.toSet(), tools.keys)
    }

    @Test
    fun `未知工具返回结构化失败`() = runTest {
        val registry = AgentToolRegistry.create(AgentToolContext(device = StubDevice()))
        val result = registry.execute(toolCall("shell"), observation())

        assertFalse(result.success)
        assertTrue(result.summary.contains("不支持的工具"))
    }

    @Test
    fun `工具异常转换为结构化失败`() = runTest {
        val registry = AgentToolRegistry(
            mapOf(
                "boom" to object : AgentTool {
                    override val name: String = "boom"
                    override val spec = agentToolSpec("boom", "测试用工具") { }

                    override suspend fun execute(
                        arguments: JsonObject,
                        observation: Observation,
                    ): AgentToolResult = error("boom")
                },
            ),
        )

        val result = registry.execute(toolCall("boom"), observation())

        assertFalse(result.success)
        assertEquals("工具执行失败", result.summary)
    }
}
