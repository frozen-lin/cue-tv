package com.ohmytv.core.agent.tools.device

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.actionResult
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.failure
import com.ohmytv.core.agent.tools.intOrNull
import com.ohmytv.core.agent.tools.putInteger
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObject

/**
 * 精确设置媒体音量。
 *
 * 逐格加减无法回答“把音量调到 30”，因此单独提供百分比入口；
 * 平台层负责换算成设备音量档位。
 */
internal class SetVolumeTool(
    private val device: DeviceGateway,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val level = arguments.intOrNull("level")
            ?: return failure(NAME, "缺少音量百分比")
        if (level !in MIN_LEVEL..MAX_LEVEL) {
            return failure(NAME, "音量百分比必须在 $MIN_LEVEL..$MAX_LEVEL 之间")
        }
        val result = device.setVolume(level)
        if (result.unsupported) {
            return actionResult(NAME, false, result.reason ?: "当前控制通道不支持设置音量")
        }
        if (!result.success) {
            return actionResult(NAME, false, result.error ?: "设置音量失败")
        }
        val media = runCatching { device.mediaState() }.getOrNull()
        return AgentToolResult(
            toolName = NAME,
            success = true,
            summary = "已把媒体音量设置为 $level%",
            mediaState = media,
        )
    }

    companion object {
        const val NAME = "set_volume"
        private const val MIN_LEVEL: Int = 0
        private const val MAX_LEVEL: Int = 100

        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "把媒体音量设置为指定百分比；用户说具体音量数值时使用。",
            required = listOf("level"),
        ) {
            putInteger("level", "音量百分比，$MIN_LEVEL..$MAX_LEVEL")
        }
    }
}
