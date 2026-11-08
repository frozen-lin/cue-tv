package com.ohmytv.core.agent.tools.device

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.actionResult
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.failure
import com.ohmytv.core.agent.tools.intOrNull
import com.ohmytv.core.agent.tools.putEnum
import com.ohmytv.core.agent.tools.putInteger
import com.ohmytv.core.agent.tools.stringOrNull
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import com.ohmytv.protocol.DeviceLimits
import kotlinx.serialization.json.JsonObject

/** 发送固定按键。 */
internal class PressKeyTool(
    private val device: DeviceGateway,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val rawKey = arguments.stringOrNull("key")
            ?: return failure(NAME, "缺少按键")
        val key = Key.values().firstOrNull { it.name.equals(rawKey, ignoreCase = true) }
            ?: return failure(NAME, "不支持的按键：$rawKey")
        val count = arguments.intOrNull("count") ?: 1
        if (count !in 1..DeviceLimits.MAX_KEY_COUNT) {
            return failure(NAME, "按键次数必须在 1..${DeviceLimits.MAX_KEY_COUNT} 之间")
        }
        val result = device.pressKey(key, count)
        return actionResult(NAME, result.success, result.error ?: "已发送按键 $key")
    }

    companion object {
        const val NAME = "press_key"

        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "发送固定按键。",
            required = listOf("key"),
        ) {
            putEnum("key", Key.values().map { it.name })
            putInteger("count", "按键次数，1..10")
        }
    }
}
