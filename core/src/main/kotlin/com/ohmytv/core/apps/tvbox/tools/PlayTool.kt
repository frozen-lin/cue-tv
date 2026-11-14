package com.ohmytv.core.apps.tvbox.tools

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.AgentToolCapability
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.putBoolean
import com.ohmytv.core.agent.tools.putInteger
import com.ohmytv.core.agent.tools.putString
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObject

/** 搜索并起播。 */
internal class PlayTool(
    private val operation: PlaybackStartOperation,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult =
        operation.run(NAME, arguments, switchSource = false)

    companion object {
        const val NAME = "play"

        /** 能力标签：起播；通用层据此识别缓存占位语义。 */
        val CAPABILITY: AgentToolCapability = AgentToolCapability.PlaybackStart

        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "搜索并起播；自动跳过黑屏、VIP、登录和购买来源。" +
                "cardNodeId 只在刚观测到结果时使用，提示过期后改用 keyword 重新搜索。",
        ) {
            putString("keyword", "中文片名")
            putString("cardNodeId", "刚观测到的搜索结果节点路径")
            putInteger("episode", "剧集序号，从 1 开始")
            putBoolean("fullscreen", "是否进入全屏")
        }
    }
}
