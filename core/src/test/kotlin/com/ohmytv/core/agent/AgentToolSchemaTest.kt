package com.ohmytv.core.agent

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AgentToolSchemaTest {

    @Test
    fun `工具集合包含全部固定原语且没有通用 shell`() {
        val names = AgentToolSchema.names

        listOf(
            "observe", "tap", "set_text", "press_key", "swipe", "launch_app", "wait",
            "screenshot", "media_state", "ask_user", "finish", "fail",
            "search", "play", "playback_action", "switch_source",
        ).forEach { assertTrue(it in names, "缺少工具 $it") }
        assertFalse("shell" in names)
        assertFalse("http" in names)
        assertFalse("exec" in names)
    }

    @Test
    fun `工具参数是合法 JSON Schema 且必需字段正确`() {
        val tools = AgentToolSchema.tools.associateBy { it.name }

        tools.values.forEach { tool ->
            val schema = Json.parseToJsonElement(tool.parametersJson).jsonObject
            assertTrue(schema["type"]?.jsonPrimitive?.content == "object")
            assertNotNull(schema["properties"], "${tool.name} 缺少 properties")
        }
        val setText = Json.parseToJsonElement(tools.getValue("set_text").parametersJson).jsonObject
        val required = setText["required"].toString()
        assertTrue(required.contains("nodeId"))
        assertTrue(required.contains("text"))

        val playback = Json.parseToJsonElement(tools.getValue("playback_action").parametersJson)
            .jsonObject
        assertTrue(playback["properties"].toString().contains("play_pause"))
    }
}
