package com.ohmytv.core.agent

import com.ohmytv.core.agent.tools.AgentToolCatalog
import com.ohmytv.core.llm.LlmTool

/** Agent 可用的固定工具集合。不包含通用 shell 或任意 HTTP 工具。 */
object AgentToolSchema {

    /** 规格由 [AgentToolCatalog] 统一生成，避免 Schema 与实现漂移。 */
    val tools: List<LlmTool> = AgentToolCatalog.specs

    val names: Set<String> = AgentToolCatalog.names
}
