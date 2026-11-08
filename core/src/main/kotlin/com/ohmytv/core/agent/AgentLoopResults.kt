package com.ohmytv.core.agent

import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.llm.LlmErrorCode
import com.ohmytv.core.llm.LlmException

/** 构造失败结果；对外文本统一脱敏。 */
internal fun agentFailure(
    code: AgentErrorCode,
    message: String,
    steps: List<AgentProgress>,
    path: AgentExecutionPath,
): AgentResult = AgentResult(
    success = false,
    summary = redactAgentText(message) ?: message,
    errorCode = code,
    error = redactAgentText(message) ?: message,
    steps = steps.toList(),
    path = path,
)

internal fun agentCancelled(
    steps: List<AgentProgress>,
    path: AgentExecutionPath,
): AgentResult = AgentResult(
    success = false,
    summary = "任务已取消",
    errorCode = AgentErrorCode.CANCELLED,
    error = "任务已取消",
    steps = steps.toList(),
    path = path,
)

/** 把 LLM 错误码映射为 Agent 错误码和面向用户的提示。 */
internal fun agentLlmFailure(
    error: LlmException,
    steps: List<AgentProgress>,
    path: AgentExecutionPath,
): AgentResult {
    val (code, message) = when (error.errorCode) {
        LlmErrorCode.UNAUTHORIZED -> AgentErrorCode.LLM_UNAUTHORIZED to
            "LLM 认证失败，请检查 API Key"
        LlmErrorCode.TIMEOUT -> AgentErrorCode.LLM_TIMEOUT to "LLM 请求超时"
        LlmErrorCode.TOOL_CALL_UNSUPPORTED -> AgentErrorCode.LLM_TOOL_CALL_UNSUPPORTED to
            "模型不支持工具调用，且 JSON 回退失败"
        LlmErrorCode.BAD_RESPONSE -> AgentErrorCode.LLM_BAD_RESPONSE to
            "LLM 返回了无法解析的响应"
    }
    return agentFailure(code, message, steps, path)
}

internal fun redactAgentText(text: String?): String? = SensitiveTextRedactor.redact(text)
