package com.ohmytv.core.agent.tools.device

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.redact
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes
import com.ohmytv.core.llm.LlmTool
import com.ohmytv.core.vision.VisionClient
import kotlinx.serialization.json.JsonObject

/** 读取当前界面；有效文本节点不足时回退视觉模型。 */
internal class ObserveTool(
    private val device: DeviceGateway,
    private val vision: VisionClient?,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val current = device.observe()
        val baseSummary = if (current.error != null) {
            "读取界面失败：${current.error}"
        } else {
            "已读取界面，包名=${current.packageName ?: "未知"}，节点数=${current.flattenNodes().size}"
        }
        val visionSummary = if (current.error == null &&
            effectiveTextNodeCount(current) < MIN_TEXT_NODES_FOR_VISION
        ) {
            describeWithVision("UI 树有效文本节点不足")
        } else {
            null
        }
        val summary = listOfNotNull(baseSummary, visionSummary).joinToString("；")
        return AgentToolResult(
            toolName = NAME,
            success = current.error == null,
            summary = redact(summary),
            observation = current,
        )
    }

    /** 有效文本节点少于 3 个时才调用视觉模型；失败不影响观测结果。 */
    private suspend fun describeWithVision(reason: String): String {
        val client = vision ?: return "视觉模型未配置"
        val shot = device.screenshot(reason)
        if (shot.error != null) {
            return "视觉回退失败：${shot.error}"
        }
        val description = runCatching { client.describe(shot, reason) }.getOrNull()
            ?: return "视觉回退失败"
        if (!description.available) {
            return description.error ?: "视觉模型未配置"
        }
        return buildString {
            append("视觉描述：")
            append(description.description ?: "无")
            if (description.suggestions.isNotEmpty()) {
                append("；建议：")
                append(description.suggestions.joinToString("、"))
            }
        }
    }

    private fun effectiveTextNodeCount(observation: Observation): Int =
        observation.flattenNodes().count { node ->
            !node.displayText().isNullOrBlank() || !node.contentDescription.isNullOrBlank()
        }

    companion object {
        const val NAME = "observe"
        private const val MIN_TEXT_NODES_FOR_VISION = 3

        val SPEC: LlmTool = agentToolSpec(NAME, "读取当前电视界面 UI 树。") { }
    }
}
