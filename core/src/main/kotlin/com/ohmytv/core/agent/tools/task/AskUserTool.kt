package com.ohmytv.core.agent.tools.task

import com.ohmytv.core.agent.AgentAnswer
import com.ohmytv.core.agent.AgentErrorCode
import com.ohmytv.core.agent.AgentQuestionGate
import com.ohmytv.core.agent.AgentQuestionRequest
import com.ohmytv.core.agent.AgentTerminal
import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.failure
import com.ohmytv.core.agent.tools.putString
import com.ohmytv.core.agent.tools.redact
import com.ohmytv.core.agent.tools.stringOrNull
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObject
import java.util.UUID

/** 任务需要用户补充信息时结束本轮并提示用户。 */
internal class AskUserTool(
    private val questionGate: AgentQuestionGate,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val question = arguments.stringOrNull("question")
            ?: return failure(NAME, "缺少问题")
        val answer = questionGate.ask(
            AgentQuestionRequest(
                id = UUID.randomUUID().toString(),
                question = question,
                defaultValue = arguments.stringOrNull("defaultValue"),
            ),
        )
        return when (answer) {
            is AgentAnswer.Answered -> AgentToolResult(
                toolName = NAME,
                success = true,
                summary = redact("用户回答：${answer.answer}"),
            )

            AgentAnswer.Timeout -> AgentToolResult(
                toolName = NAME,
                success = false,
                summary = "等待用户回答超时",
                terminal = AgentTerminal.Fail(
                    reason = "等待用户回答超时",
                    errorCode = AgentErrorCode.USER_INPUT_TIMEOUT,
                ),
            )

            AgentAnswer.Unavailable -> AgentToolResult(
                toolName = NAME,
                success = false,
                summary = "无法向用户提问",
                terminal = AgentTerminal.Fail(
                    reason = "无法向用户提问，请确认手机连接正常",
                    errorCode = AgentErrorCode.INVALID_REQUEST,
                ),
            )
        }
    }

    companion object {
        const val NAME = "ask_user"

        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "任务需要用户补充信息时结束本轮并提示用户。",
            required = listOf("question"),
        ) {
            putString("question", "需要用户回答的问题")
        }
    }
}
