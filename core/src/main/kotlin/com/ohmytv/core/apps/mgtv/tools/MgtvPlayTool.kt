package com.ohmytv.core.apps.mgtv.tools

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.AgentToolCapability
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.failure
import com.ohmytv.core.agent.tools.putString
import com.ohmytv.core.agent.tools.redact
import com.ohmytv.core.agent.tools.stringOrNull
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObject

/** 按片名点选芒果TV搜索结果卡片；首次点击聚焦，再次确认打开详情。 */
internal class MgtvPlayTool(
    private val device: DeviceGateway,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val title = arguments.stringOrNull("title")
            ?: return failure(NAME, "缺少片名")
        val match = findCard(observation, title)
            ?: return failure(NAME, "当前界面没有「${redact(title)}」结果，请先搜索")
        val tapped = device.tap(
            nodeId = match.first.nodeId,
            expectedText = match.first.text,
            expectedResourceId = match.first.resourceId,
            expectedBounds = match.first.bounds,
        )
        if (!tapped.success) {
            return failure(NAME, tapped.error ?: "点选结果失败")
        }

        // 首次点击只聚焦卡片；仍在结果页时再确认一次打开详情。
        val refreshed = device.observe()
        val stillOnResults = findCard(refreshed, title)
        if (stillOnResults != null) {
            val confirmed = device.tap(
                nodeId = stillOnResults.first.nodeId,
                expectedText = stillOnResults.first.text,
                expectedResourceId = stillOnResults.first.resourceId,
                expectedBounds = stillOnResults.first.bounds,
            )
            if (!confirmed.success) {
                return failure(NAME, confirmed.error ?: "打开详情失败")
            }
        }

        val media = runCatching { device.mediaState() }.getOrNull()
        return AgentToolResult(
            toolName = NAME,
            success = true,
            summary = "已打开《${redact(match.second)}》；免费内容在贴片广告结束后进入正片，" +
                "VIP 内容可能需要登录",
            mediaState = media,
        )
    }

    private fun findCard(observation: Observation, title: String) =
        observation.selectableTitles().firstOrNull { (_, text) -> text == title }
            ?: observation.selectableTitles().firstOrNull { (_, text) -> text.contains(title) }

    companion object {
        const val NAME = "mgtv_play"
        /** 起播能力标签：与通用缓存占位逻辑共用语义。 */
        val CAPABILITY: AgentToolCapability = AgentToolCapability.PlaybackStart
        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "在当前芒果TV搜索结果中按片名点选并打开详情；需要先搜索或观察到卡片。",
            required = listOf("title"),
        ) {
            putString("title", "搜索结果卡片标题")
        }
    }
}
