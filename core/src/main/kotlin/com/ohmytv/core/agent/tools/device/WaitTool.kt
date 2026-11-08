package com.ohmytv.core.agent.tools.device

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.failure
import com.ohmytv.core.agent.tools.longOrNull
import com.ohmytv.core.agent.tools.putInteger
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObject

/** 等待指定时间。 */
internal class WaitTool(
    private val device: DeviceGateway,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val ms = arguments.longOrNull("ms")
            ?: return failure(NAME, "缺少等待时间")
        if (ms !in 1..MAX_WAIT_MS) {
            return failure(NAME, "等待时间必须在 1..$MAX_WAIT_MS 毫秒之间")
        }
        device.waitFor(ms)
        return AgentToolResult(NAME, success = true, summary = "已等待 ${ms}ms")
    }

    companion object {
        const val NAME = "wait"
        private const val MAX_WAIT_MS = 10_000L

        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "等待指定时间，最多 10000 毫秒。",
            required = listOf("ms"),
        ) {
            putInteger("ms", "等待毫秒数，1..10000")
        }
    }
}
