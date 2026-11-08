package com.ohmytv.core.agent.tools.device

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.actionResult
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.failure
import com.ohmytv.core.agent.tools.longOrNull
import com.ohmytv.core.agent.tools.putEnum
import com.ohmytv.core.agent.tools.putInteger
import com.ohmytv.core.agent.tools.stringOrNull
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.SwipeDirection
import com.ohmytv.core.llm.LlmTool
import com.ohmytv.protocol.DeviceLimits
import kotlinx.serialization.json.JsonObject

/** 按固定方向滑动列表。 */
internal class SwipeTool(
    private val device: DeviceGateway,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val rawDirection = arguments.stringOrNull("direction")
            ?: return failure(NAME, "缺少滑动方向")
        val direction = SwipeDirection.values()
            .firstOrNull { it.name.equals(rawDirection, ignoreCase = true) }
            ?: return failure(NAME, "不支持的滑动方向：$rawDirection")
        val duration = arguments.longOrNull("durationMs") ?: DEFAULT_SWIPE_DURATION_MS
        if (duration !in DeviceLimits.MIN_SWIPE_DURATION_MS..DeviceLimits.MAX_SWIPE_DURATION_MS) {
            return failure(
                NAME,
                "滑动时长必须在 ${DeviceLimits.MIN_SWIPE_DURATION_MS}.." +
                    "${DeviceLimits.MAX_SWIPE_DURATION_MS} 毫秒之间",
            )
        }
        val result = device.swipe(direction, duration)
        return actionResult(NAME, result.success, result.error ?: "已向 $direction 滑动")
    }

    companion object {
        const val NAME = "swipe"
        private const val DEFAULT_SWIPE_DURATION_MS = 300L

        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "按固定方向滑动列表。",
            required = listOf("direction"),
        ) {
            putEnum("direction", SwipeDirection.values().map { it.name })
            putInteger("durationMs", "滑动时长，100..2000 毫秒")
        }
    }
}
