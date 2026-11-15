package com.ohmytv.core.llm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.logging.Level
import java.util.logging.Logger

private val logger: Logger = Logger.getLogger(OpenAiCompatibleLlmClient::class.java.name)

/**
 * OpenAI 兼容的 `/chat/completions` 客户端。
 *
 * - 只使用 [HttpURLConnection]，不引入 OkHttp/Ktor，便于 core 在纯 JVM 与 Android 共用。
 * - 支持 `tools` / `tool_choice=auto` 和 `tool_calls` 解析。
 * - 日志只记录状态码、耗时和 token 数，绝不记录 API Key、请求体或响应体。
 */
class OpenAiCompatibleLlmClient(
    baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
    /** 是否请求模型开启深度思考；端点不支持时自动回退一次。 */
    private val reasoningEnabled: Boolean = false,
) : LlmClient {

    private val endpoint: String = baseUrl.trimEnd('/') + "/chat/completions"

    init {
        require(baseUrl.startsWith("http://") || baseUrl.startsWith("https://")) {
            "LLM base_url 必须以 http:// 或 https:// 开头"
        }
        // 本地端点允许空 Key；云端端点必须填写 Key 由配置校验层保证。
        require(model.isNotBlank()) { "LLM 模型不能为空" }
        require(connectTimeoutMs > 0) { "连接超时必须大于 0" }
        require(readTimeoutMs > 0) { "读取超时必须大于 0" }
    }

    override suspend fun complete(request: LlmRequest): LlmResponse =
        runInterruptible(Dispatchers.IO) { execute(request) }

    private fun execute(request: LlmRequest, includeReasoning: Boolean = reasoningEnabled): LlmResponse {
        val startedAt = System.nanoTime()
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                doOutput = true
                // 不跟随重定向，避免 Authorization 被带到其他主机。
                instanceFollowRedirects = false
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                // 本地端点不填 Key 时不发送 Authorization 头。
                if (apiKey.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $apiKey")
                }
            }
            val body = buildRequestBody(request, includeReasoning)
            connection.outputStream.use { output ->
                output.write(body.toByteArray(Charsets.UTF_8))
            }
            val status = connection.responseCode
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
            val responseBody = readBody(connection, status)
            if (status !in 200..299) {
                logFailure(status, elapsedMs)
                // 端点不认思考参数时去掉它重试一次，避免增强参数导致整个任务失败。
                if (includeReasoning && status == 400 && mentionsThinking(responseBody)) {
                    return execute(request, includeReasoning = false)
                }
                throw mapHttpError(status, responseBody)
            }
            val parsed = parseResponse(responseBody)
            logSuccess(status, elapsedMs, parsed.promptTokens, parsed.completionTokens)
            return parsed.response
        } catch (error: LlmException) {
            throw error
        } catch (error: SocketTimeoutException) {
            logFailure(-1, (System.nanoTime() - startedAt) / 1_000_000L)
            throw LlmException(LlmErrorCode.TIMEOUT, "LLM 请求超时", error)
        } catch (error: InterruptedIOException) {
            throw CancellationException("LLM 请求已取消")
        } catch (error: IOException) {
            logFailure(-1, (System.nanoTime() - startedAt) / 1_000_000L)
            throw LlmException(LlmErrorCode.BAD_RESPONSE, "LLM 网络请求失败", error)
        } finally {
            connection?.disconnect()
        }
    }

    private fun readBody(connection: HttpURLConnection, status: Int): String {
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            ?: return ""
        return stream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(READ_BUFFER_BYTES)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) {
                    break
                }
                total += read
                if (total > MAX_RESPONSE_BYTES) {
                    throw LlmException(LlmErrorCode.BAD_RESPONSE, "LLM 响应过大")
                }
                output.write(buffer, 0, read)
            }
            output.toString(Charsets.UTF_8.name())
        }
    }

    private fun buildRequestBody(request: LlmRequest, includeReasoning: Boolean): String = buildJsonObject {
        put("model", model)
        put("temperature", 0)
        if (includeReasoning) {
            // 火山方舟等端点用 thinking 开关启用深度思考；不支持的端点由调用方回退。
            putJsonObject("thinking") {
                put("type", "enabled")
            }
        }
        put(
            "messages",
            buildJsonArray {
                request.messages.forEach { message -> add(message.toJson()) }
            },
        )
        if (request.tools.isNotEmpty()) {
            put(
                "tools",
                buildJsonArray {
                    request.tools.forEach { tool ->
                        addJsonObject {
                            put("type", "function")
                            putJsonObject("function") {
                                put("name", tool.name)
                                put("description", tool.description)
                                put("parameters", parseParameters(tool.parametersJson))
                            }
                        }
                    }
                },
            )
            put("tool_choice", "auto")
        }
    }.toString()

    private fun parseParameters(raw: String): JsonObject =
        runCatching { Json.parseToJsonElement(raw).jsonObject }
            .getOrElse { buildJsonObject { put("type", "object") } }

    private fun LlmMessage.toJson(): JsonObject = buildJsonObject {
        put("role", role)
        when {
            // 图片消息使用 OpenAI 多模态 content 数组；文本模型收到会返回 400。
            imageDataUrl != null -> put(
                "content",
                buildJsonArray {
                    addJsonObject {
                        put("type", "text")
                        put("text", content ?: "")
                    }
                    addJsonObject {
                        put("type", "image_url")
                        putJsonObject("image_url") {
                            put("url", imageDataUrl)
                        }
                    }
                },
            )

            role == "assistant" && toolCalls.isNotEmpty() -> {
                if (content == null) {
                    put("content", JsonNull)
                } else {
                    put("content", content)
                }
                put(
                    "tool_calls",
                    buildJsonArray {
                        toolCalls.forEach { call ->
                            addJsonObject {
                                put("id", call.id)
                                put("type", "function")
                                putJsonObject("function") {
                                    put("name", call.name)
                                    put("arguments", call.argumentsJson)
                                }
                            }
                        }
                    },
                )
            }

            role == "tool" -> {
                put("tool_call_id", toolCallId ?: "")
                put("content", content ?: "")
            }

            else -> put("content", content ?: "")
        }
    }

    private fun parseResponse(body: String): ParsedResponse {
        val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw LlmException(LlmErrorCode.BAD_RESPONSE, "LLM 响应不是合法 JSON")
        val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
            ?: throw LlmException(LlmErrorCode.BAD_RESPONSE, "LLM 响应缺少 choices")
        val message = choice["message"] as? JsonObject
            ?: throw LlmException(LlmErrorCode.BAD_RESPONSE, "LLM 响应缺少 message")
        val content = (message["content"] as? JsonPrimitive)
            ?.takeIf { it !is JsonNull }
            ?.contentOrNull
        val reasoning = (message["reasoning_content"] as? JsonPrimitive)
            ?.takeIf { it !is JsonNull }
            ?.contentOrNull
        val toolCalls = (message["tool_calls"] as? JsonArray)
            ?.mapNotNull { element -> (element as? JsonObject)?.toToolCall() }
            .orEmpty()
        if (content.isNullOrBlank() && toolCalls.isEmpty()) {
            throw LlmException(LlmErrorCode.BAD_RESPONSE, "LLM 响应既没有内容也没有工具调用")
        }
        val finishReason = (choice["finish_reason"] as? JsonPrimitive)?.contentOrNull
        val usage = root["usage"]?.jsonObject
        return ParsedResponse(
            response = LlmResponse(
                message = LlmMessage(
                    role = "assistant",
                    content = content,
                    toolCalls = toolCalls,
                ),
                finishReason = finishReason,
                reasoning = reasoning,
            ),
            promptTokens = (usage?.get("prompt_tokens") as? JsonPrimitive)?.contentOrNull,
            completionTokens = (usage?.get("completion_tokens") as? JsonPrimitive)?.contentOrNull,
        )
    }

    private fun JsonObject.toToolCall(): LlmToolCall? {
        val function = this["function"] as? JsonObject ?: return null
        val name = (function["name"] as? JsonPrimitive)?.contentOrNull
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val arguments = when (val raw = function["arguments"]) {
            is JsonPrimitive -> raw.content
            is JsonObject -> raw.toString()
            else -> "{}"
        }
        val id = (this["id"] as? JsonPrimitive)?.contentOrNull ?: "call-${name.hashCode()}"
        return LlmToolCall(id = id, name = name, argumentsJson = arguments)
    }

    private fun mapHttpError(status: Int, body: String): LlmException = when {
        status in 300..399 -> LlmException(
            LlmErrorCode.BAD_RESPONSE,
            "LLM 端点返回重定向（HTTP $status），已拒绝跟随",
        )

        status == 401 || status == 403 -> LlmException(
            LlmErrorCode.UNAUTHORIZED,
            "LLM 认证失败（HTTP $status）",
        )

        status == 400 && isToolCallUnsupported(body) -> LlmException(
            LlmErrorCode.TOOL_CALL_UNSUPPORTED,
            "模型不支持工具调用（HTTP 400）",
        )

        status == 408 || status == 504 -> LlmException(
            LlmErrorCode.TIMEOUT,
            "LLM 请求超时（HTTP $status）",
        )

        status >= 500 -> LlmException(
            LlmErrorCode.BAD_RESPONSE,
            "LLM 服务端错误（HTTP $status）",
        )

        else -> LlmException(
            LlmErrorCode.BAD_RESPONSE,
            "LLM 请求失败（HTTP $status）",
        )
    }

    /** 判断 400 响应是否在抱怨思考参数；只用于决定是否回退。 */
    private fun mentionsThinking(body: String): Boolean {
        val lower = body.lowercase()
        return "thinking" in lower || "reasoning" in lower
    }

    private fun isToolCallUnsupported(body: String): Boolean {
        val lower = body.lowercase()
        val mentionsTool = "tool" in lower || "function" in lower
        val unsupported = "not support" in lower ||
            "unsupported" in lower ||
            "does not support" in lower ||
            "unknown field" in lower ||
            "unrecognized" in lower ||
            "不支持" in lower
        return mentionsTool && unsupported
    }

    private fun logSuccess(
        status: Int,
        elapsedMs: Long,
        promptTokens: String?,
        completionTokens: String?,
    ) {
        logger.info(
            "LLM 请求完成：状态=$status，耗时=${elapsedMs}ms，" +
                "输入tokens=${promptTokens ?: "未知"}，输出tokens=${completionTokens ?: "未知"}",
        )
    }

    private fun logFailure(status: Int, elapsedMs: Long) {
        logger.log(Level.WARNING, "LLM 请求失败：状态=$status，耗时=${elapsedMs}ms")
    }

    private data class ParsedResponse(
        val response: LlmResponse,
        val promptTokens: String?,
        val completionTokens: String?,
    )

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS: Int = 10_000
        const val DEFAULT_READ_TIMEOUT_MS: Int = 30_000
        /** 防止恶意或异常端点用超大响应耗尽电视内存。 */
        const val MAX_RESPONSE_BYTES: Int = 2 * 1024 * 1024
        private const val READ_BUFFER_BYTES: Int = 8 * 1024
    }
}
