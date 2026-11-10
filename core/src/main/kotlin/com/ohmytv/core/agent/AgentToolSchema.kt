package com.ohmytv.core.agent

import com.ohmytv.core.agent.tools.AgentToolCatalog
import com.ohmytv.core.llm.LlmTool

/**
 * Agent 可用的工具集合。不包含通用 shell 或任意 HTTP 工具。
 *
 * 插件专属工具由激活插件贡献（见 AgentToolCatalog.specsFor），
 * 此处只保留全场景通用的基础集合。
 */
object AgentToolSchema {

    /** 通用工具规格；插件工具通过 AgentToolCatalog.specsFor(context) 生成。 */
    val tools: List<LlmTool> = AgentToolCatalog.commonSpecs

    val names: Set<String> = tools.map { it.name }.toSet()
}
