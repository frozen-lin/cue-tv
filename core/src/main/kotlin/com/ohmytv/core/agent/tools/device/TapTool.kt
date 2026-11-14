package com.ohmytv.core.agent.tools.device

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.actionResult
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.containsPoint
import com.ohmytv.core.agent.tools.failure
import com.ohmytv.core.agent.tools.intOrNull
import com.ohmytv.core.agent.tools.putInteger
import com.ohmytv.core.agent.tools.putString
import com.ohmytv.core.agent.tools.stringOrNull
import com.ohmytv.core.agent.tools.validateNodeId
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes
import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObject

/** 点击节点或坐标；坐标必须命中当前观测中的节点。 */
internal class TapTool(
    private val device: DeviceGateway,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val nodeId = arguments.stringOrNull("nodeId")
        if (nodeId != null) {
            validateNodeId(nodeId)?.let { return failure(NAME, it) }
            val node = observation.flattenNodes().firstOrNull { it.nodeId == nodeId }
                ?: return failure(NAME, "节点已过期，请重新观察界面")
            val result = device.tap(
                nodeId = node.nodeId,
                expectedText = node.displayText(),
                expectedResourceId = node.resourceId,
                expectedBounds = node.bounds,
                expectedObservation = observation,
            )
            return actionResult(NAME, result.success, result.error ?: result.reason ?: "已点击节点 ${node.nodeId}")
        }

        val x = arguments.intOrNull("x")
        val y = arguments.intOrNull("y")
        if (x == null || y == null) {
            return failure(NAME, "需要提供 nodeId 或 x、y 坐标")
        }
        val screen = device.status().screenSize
            ?: return failure(NAME, "无法确认屏幕尺寸，请改用 nodeId 点击")
        if (x !in 0..screen.width || y !in 0..screen.height) {
            return failure(NAME, "坐标超出屏幕范围")
        }
        // 坐标必须命中当前观测中的节点，否则无法做危险操作分类，直接拒绝。
        observation.flattenNodes().firstOrNull { it.bounds.containsPoint(x, y) }
            ?: return failure(NAME, "无法定位坐标对应节点，请使用 nodeId")
        val result = device.tap(x = x, y = y, expectedObservation = observation)
        return actionResult(NAME, result.success, result.error ?: result.reason ?: "已点击坐标 ($x, $y)")
    }

    companion object {
        const val NAME = "tap"

        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "点击节点或屏幕坐标；优先使用 nodeId。",
            required = emptyList(),
        ) {
            putString("nodeId", "上一次观测中的节点路径")
            putInteger("x", "屏幕横坐标，与 nodeId 二选一")
            putInteger("y", "屏幕纵坐标，与 nodeId 二选一")
        }
    }
}
