package com.ohmytv.core.apps.history

import com.ohmytv.core.agent.tools.AgentToolContext
import com.ohmytv.core.agent.tools.AgentToolDefinition
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.AgentTerminal
import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObject

/** 打开插件历史页的通用 Agent 工具；三个插件只注入自己的名称、包名与入口知识。 */
internal class AppHistoryTool(
    private val device: DeviceGateway,
    private val toolName: String,
    private val appName: String,
    private val packageName: String,
    private val navigation: AppHistoryNavigation,
) : AgentTool {
    override val name: String = toolName
    override val spec: LlmTool = spec(toolName, appName)

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val result = AppHistoryOpener(device).open(
            initial = observation,
            packageName = packageName,
            appName = appName,
            navigation = navigation,
        )
        return AgentToolResult(
            toolName = toolName,
            success = result.success,
            summary = result.message,
            observation = result.observation,
            terminal = if (result.success) {
                AgentTerminal.Finish(success = true, summary = result.message)
            } else {
                null
            },
        )
    }

    companion object {
        fun definition(
            name: String,
            appName: String,
            packageName: String,
            navigation: AppHistoryNavigation,
        ): (AgentToolContext) -> AgentToolDefinition = { context ->
            AgentToolDefinition(spec(name, appName)) {
                AppHistoryTool(context.device, name, appName, packageName, navigation)
            }
        }

        private fun spec(name: String, appName: String): LlmTool = agentToolSpec(
            name = name,
            description = "打开${appName}的历史记录页，查看最近看过的节目。",
        ) { }
    }
}
