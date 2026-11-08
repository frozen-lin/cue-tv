package com.ohmytv.core.agent.tools

import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 构造工具 JSON Schema 的共享辅助函数。 */
internal fun agentToolSpec(
    name: String,
    description: String,
    required: List<String> = emptyList(),
    properties: JsonObjectBuilder.() -> Unit,
): LlmTool = LlmTool(
    name = name,
    description = description,
    parametersJson = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject(properties))
        put("required", buildJsonArray { required.forEach { add(JsonPrimitive(it)) } })
    }.toString(),
)

internal fun JsonObjectBuilder.putString(name: String, description: String) {
    put(name, buildJsonObject {
        put("type", "string")
        put("description", description)
    })
}

internal fun JsonObjectBuilder.putInteger(name: String, description: String) {
    put(name, buildJsonObject {
        put("type", "integer")
        put("description", description)
    })
}

internal fun JsonObjectBuilder.putBoolean(name: String, description: String) {
    put(name, buildJsonObject {
        put("type", "boolean")
        put("description", description)
    })
}

internal fun JsonObjectBuilder.putEnum(name: String, values: List<String>) {
    put(name, buildJsonObject {
        put("type", "string")
        put("enum", buildJsonArray { values.forEach { add(JsonPrimitive(it)) } })
    })
}
