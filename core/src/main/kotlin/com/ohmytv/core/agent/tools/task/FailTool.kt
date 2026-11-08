package com.ohmytv.core.agent.tools.task

import com.ohmytv.core.agent.AgentTerminal
import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.putString
import com.ohmytv.core.agent.tools.redact
import com.ohmytv.core.agent.tools.stringOrNull
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObject

/** 任务无法继续。 */
internal class FailTool : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val reason = arguments.stringOrNull("reason") ?: "任务无法继续"
        return AgentToolResult(
            toolName = NAME,
            success = false,
            summary = redact(reason),
            terminal = AgentTerminal.Fail(reason = redact(reason)),
        )
    }

    companion object {
        const val NAME = "fail"

        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "任务无法继续。",
            required = listOf("reason"),
        ) {
            putString("reason", "失败原因")
        }
    }
}
