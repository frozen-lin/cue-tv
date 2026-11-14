package com.ohmytv.core.apps.tvbox.tools

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.AgentToolCapability
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.putInteger
import com.ohmytv.core.agent.tools.putString
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObject

/** 重新起播并触发自动换源。 */
internal class SwitchSourceTool(
    private val operation: PlaybackStartOperation,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult =
        operation.run(NAME, arguments, switchSource = true)

    companion object {
        const val NAME = "switch_source"

        /** 能力标签：换源；与起播共用缓存占位语义。 */
        val CAPABILITY: AgentToolCapability = AgentToolCapability.PlaybackSwitchSource

        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "重新起播并触发自动换源；当前来源仍可用时可能仍选择同一来源。",
            required = listOf("keyword"),
        ) {
            putString("keyword", "中文片名")
            putInteger("episode", "剧集序号，从 1 开始")
        }
    }
}
