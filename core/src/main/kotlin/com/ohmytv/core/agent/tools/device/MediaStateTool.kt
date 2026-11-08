package com.ohmytv.core.agent.tools.device

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObject

/** 读取当前播放状态。 */
internal class MediaStateTool(
    private val device: DeviceGateway,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val media = device.mediaState()
        return AgentToolResult(
            toolName = NAME,
            success = true,
            summary = "播放状态：${media.playbackState.name.lowercase()}",
            mediaState = media,
        )
    }

    companion object {
        const val NAME = "media_state"

        val SPEC: LlmTool = agentToolSpec(NAME, "读取当前播放状态。") { }
    }
}
