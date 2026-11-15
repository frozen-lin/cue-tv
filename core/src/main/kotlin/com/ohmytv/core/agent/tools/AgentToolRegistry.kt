package com.ohmytv.core.agent.tools

import com.ohmytv.core.agent.AgentToolCall
import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.device.Observation
import kotlinx.coroutines.CancellationException

/** 按名称分发工具调用；未知工具和异常统一转为结构化失败结果。 */
internal class AgentToolRegistry(
    private val tools: Map<String, AgentTool>,
    private val launches: LaunchTracker = LaunchTracker(),
) {
    val names: Set<String> get() = tools.keys

    suspend fun execute(call: AgentToolCall, observation: Observation): AgentToolResult {
        val tool = tools[call.name]
            ?: return failure(call.name, "不支持的工具：${call.name}")
        val result = try {
            tool.execute(call.arguments, observation)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failure(call.name, "工具执行失败")
        }
        // 只有紧邻 finish 的启动记录才有校验意义；后续动作发生后自动失效。
        if (call.name != LAUNCH_APP_NAME) {
            launches.clear()
        }
        return result
    }

    companion object {
        private const val LAUNCH_APP_NAME: String = "launch_app"

        fun create(context: AgentToolContext): AgentToolRegistry =
            AgentToolRegistry(
                tools = AgentToolCatalog.instantiate(context).associateBy { it.name },
                launches = context.launches,
            )
    }
}
