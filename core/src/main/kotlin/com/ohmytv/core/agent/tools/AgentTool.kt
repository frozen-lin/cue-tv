package com.ohmytv.core.agent.tools

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObject

/**
 * 单个 Agent 工具。
 *
 * 新增工具时实现本接口，并在 [AgentToolCatalog] 注册一次即可同时获得
 * 提示词规格、运行时实例和分发能力。
 */
interface AgentTool {
    val name: String

    /** 暴露给 LLM 的 JSON Schema。 */
    val spec: LlmTool

    suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult
}

/** 工具规格与运行时工厂的绑定，用于从同一份定义生成 Schema 和实例。 */
class AgentToolDefinition(
    val spec: LlmTool,
    /** 领域能力标签；默认 Generic，由插件在定义时声明。 */
    val capability: AgentToolCapability = AgentToolCapability.Generic,
    val factory: (AgentToolContext) -> AgentTool,
)
