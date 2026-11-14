package com.ohmytv.core.agent.tools.device

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.actionResult
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.booleanOrDefault
import com.ohmytv.core.agent.tools.failure
import com.ohmytv.core.agent.tools.putBoolean
import com.ohmytv.core.agent.tools.putString
import com.ohmytv.core.agent.tools.stringOrNull
import com.ohmytv.core.agent.tools.validateNodeId
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes
import com.ohmytv.core.llm.LlmTool
import com.ohmytv.protocol.DeviceLimits
import kotlinx.serialization.json.JsonObject

/** 向输入框写入文本；写入前用当前观测校验节点没有变化。 */
internal class SetTextTool(
    private val device: DeviceGateway,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val nodeId = arguments.stringOrNull("nodeId")
            ?: return failure(NAME, "缺少 nodeId")
        validateNodeId(nodeId)?.let { return failure(NAME, it) }
        val text = arguments.stringOrNull("text")
            ?: return failure(NAME, "缺少文本")
        if (text.length > DeviceLimits.MAX_SET_TEXT_LENGTH) {
            return failure(NAME, "文本不能超过 ${DeviceLimits.MAX_SET_TEXT_LENGTH} 个字符")
        }
        // 用当前观测校验节点，跨通道写入前拒绝已变化的节点。
        val node = observation.flattenNodes().firstOrNull { it.nodeId == nodeId }
            ?: return failure(NAME, "节点已过期，请重新观察界面")
        val submit = arguments.booleanOrDefault("submit", false)
        val result = device.setText(
            nodeId = nodeId,
            text = text,
            submit = submit,
            expectedText = node.displayText(),
            expectedResourceId = node.resourceId,
            expectedBounds = node.bounds,
        )
        return actionResult(NAME, result.success, result.error ?: result.reason ?: "已输入文本")
    }

    companion object {
        const val NAME = "set_text"

        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "向输入框写入文本，最多 200 字。",
            required = listOf("nodeId", "text"),
        ) {
            putString("nodeId", "输入框节点路径")
            putString("text", "要写入的文本，最多 200 字")
            putBoolean("submit", "写入后是否提交")
        }
    }
}
