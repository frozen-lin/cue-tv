package com.ohmytv.core.apps.qigua.tools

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

/** 点选银河奇异果搜索结果卡片并起播。 */
internal class QiguaPlayTool(
    private val device: DeviceGateway,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val title = arguments.stringOrNull("title")
            ?: return failure(NAME, "缺少片名")
        val match = observation.selectableTitles().firstOrNull { (_, text) -> text == title }
            ?: observation.selectableTitles().firstOrNull { (_, text) -> text.contains(title) }
            ?: return failure(NAME, "当前界面没有「${redact(title)}」结果，请先搜索")
        val node = match.first
        val tapped = device.tap(
            nodeId = node.nodeId,
            expectedText = node.text,
            expectedResourceId = node.resourceId,
            expectedBounds = node.bounds,
        )
        if (!tapped.success) {
            return failure(NAME, tapped.error ?: "点选结果失败")
        }
        val media = runCatching { device.mediaState() }.getOrNull()
        return AgentToolResult(
            toolName = NAME,
            success = true,
            summary = "已点选《${redact(match.second)}》，贴片广告结束后进入正片",
            mediaState = media,
        )
    }

    companion object {
        const val NAME = "qigua_play"
        /** 起播能力标签：与通用缓存占位逻辑共用语义。 */
        val CAPABILITY: AgentToolCapability = AgentToolCapability.PlaybackStart
        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "在当前银河奇异果搜索结果中按片名点选并起播；" +
                "需要先搜索或在结果页观察到该卡片。",
            required = listOf("title"),
        ) {
            putString("title", "搜索结果卡片标题")
        }
    }
}
