package com.ohmytv.core.agent.tools.device

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.actionResult
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.failure
import com.ohmytv.core.agent.tools.putString
import com.ohmytv.core.agent.tools.stringOrNull
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObject

/** 启动应用；黑名单内的包名会被拒绝。 */
internal class LaunchAppTool(
    private val device: DeviceGateway,
    private val deniedLaunchPackages: Set<String>,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val packageName = arguments.stringOrNull("packageName")
            ?: return failure(NAME, "缺少包名")
        if (packageName in deniedLaunchPackages) {
            return failure(NAME, "包名在黑名单内：$packageName")
        }
        val result = device.launchApp(packageName)
        return actionResult(NAME, result.success, result.error ?: "已启动 $packageName")
    }

    companion object {
        const val NAME = "launch_app"

        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "启动指定应用。",
            required = listOf("packageName"),
        ) {
            putString("packageName", "目标应用包名")
        }
    }
}
