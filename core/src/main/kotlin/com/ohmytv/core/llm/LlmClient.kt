package com.ohmytv.core.llm

/** 提供给 LLM 的工具声明，参数使用 JSON Schema 文本。 */
data class LlmTool(
    val name: String,
    val description: String,
    val parametersJson: String,
)

data class LlmToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String,
)

data class LlmMessage(
    val role: String,
    val content: String? = null,
    val toolCalls: List<LlmToolCall> = emptyList(),
    val toolCallId: String? = null,
    /** 可选的图片 data URL；非空时 content 按 OpenAI 多模态数组发送。 */
    val imageDataUrl: String? = null,
)

data class LlmRequest(
    val messages: List<LlmMessage>,
    val tools: List<LlmTool> = emptyList(),
)

data class LlmResponse(
    val message: LlmMessage,
    val finishReason: String? = null,
    /** 推理模型返回的思考内容；只用于展示与审计摘要，不进入协议。 */
    val reasoning: String? = null,
)

/** OpenAI 兼容的 LLM 客户端抽象。 */
interface LlmClient {
    suspend fun complete(request: LlmRequest): LlmResponse
}

/** LLM 调用的结构化错误分类，Agent 层再映射为 [com.ohmytv.core.agent.AgentErrorCode]。 */
enum class LlmErrorCode {
    UNAUTHORIZED,
    TIMEOUT,
    TOOL_CALL_UNSUPPORTED,
    BAD_RESPONSE,
}

/** LLM 调用失败。消息中不得包含 API Key、令牌或请求体。 */
class LlmException(
    val errorCode: LlmErrorCode,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
