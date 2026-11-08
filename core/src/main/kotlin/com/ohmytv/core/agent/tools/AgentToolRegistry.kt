package com.ohmytv.core.agent.tools

import com.ohmytv.core.agent.AgentToolCall
import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.device.Observation
import kotlinx.coroutines.CancellationException

/** 按名称分发工具调用；未知工具和异常统一转为结构化失败结果。 */
internal class AgentToolRegistry(
    private val tools: Map<String, AgentTool>,
) {
    val names: Set<String> get() = tools.keys

    suspend fun execute(call: AgentToolCall, observation: Observation): AgentToolResult {
        val tool = tools[call.name]
            ?: return failure(call.name, "不支持的工具：${call.name}")
        return try {
            tool.execute(call.arguments, observation)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failure(call.name, "工具执行失败")
        }
    }

    companion object {
        fun create(context: AgentToolContext): AgentToolRegistry =
            AgentToolRegistry(AgentToolCatalog.instantiate(context).associateBy { it.name })
    }
}
