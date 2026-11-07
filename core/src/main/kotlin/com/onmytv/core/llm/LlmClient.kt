package com.onmytv.core.llm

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
)

data class LlmRequest(
    val messages: List<LlmMessage>,
    val tools: List<LlmTool> = emptyList(),
)

data class LlmResponse(
    val message: LlmMessage,
    val finishReason: String? = null,
)

/** OpenAI 兼容的 LLM 客户端抽象。 */
interface LlmClient {
    suspend fun complete(request: LlmRequest): LlmResponse
}
