package com.ohmytv.core.llm

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OpenAiCompatibleLlmClientTest {

    @Test
    fun `请求结构包含认证模型工具和温度`() = runTest {
        val captured = CopyOnWriteArrayList<CapturedRequest>()
        withServer(
            captured = captured,
            responseBody = """
                {"choices":[{"message":{"role":"assistant","content":"执行",
                "tool_calls":[{"id":"c1","type":"function","function":
                {"name":"tap","arguments":"{\"nodeId\":\"0.1\"}"}}]},
                "finish_reason":"tool_calls"}],
                "usage":{"prompt_tokens":10,"completion_tokens":5}}
            """.trimIndent(),
        ) { baseUrl ->
            val client = OpenAiCompatibleLlmClient(baseUrl, "test-key", "test-model")
            val response = client.complete(
                LlmRequest(
                    messages = listOf(
                        LlmMessage(role = "system", content = "系统"),
                        LlmMessage(role = "user", content = "目标"),
                    ),
                    tools = listOf(LlmTool("tap", "点击", """{"type":"object"}""")),
                ),
            )

            val call = response.message.toolCalls.single()
            assertEquals("tap", call.name)
            assertEquals("""{"nodeId":"0.1"}""", call.argumentsJson)

            val request = captured.single()
            assertEquals("POST", request.method)
            assertEquals("/v1/chat/completions", request.path)
            assertEquals("Bearer test-key", request.authorization)
            val body = Json.parseToJsonElement(request.body).jsonObject
            assertEquals("test-model", body["model"]?.jsonPrimitive?.content)
            assertEquals("0", body["temperature"]?.jsonPrimitive?.content)
            assertEquals("auto", body["tool_choice"]?.jsonPrimitive?.content)
            assertEquals(1, body["tools"]?.jsonArray?.size)
            assertEquals(2, body["messages"]?.jsonArray?.size)
        }
    }

    @Test
    fun `图片消息使用多模态 content 数组`() = runTest {
        val captured = CopyOnWriteArrayList<CapturedRequest>()
        withServer(
            captured = captured,
            responseBody = """{"choices":[{"message":{"role":"assistant","content":"看到界面"}}]}""",
        ) { baseUrl ->
            val client = OpenAiCompatibleLlmClient(baseUrl, "test-key", "test-model")
            client.complete(
                LlmRequest(
                    messages = listOf(
                        LlmMessage(
                            role = "user",
                            content = "描述",
                            imageDataUrl = "data:image/png;base64,AQID",
                        ),
                    ),
                ),
            )

            val body = Json.parseToJsonElement(captured.single().body).jsonObject
            val content = body["messages"]!!.jsonArray.single().jsonObject["content"]!!.jsonArray
            assertEquals("text", content[0].jsonObject["type"]!!.jsonPrimitive.content)
            assertEquals("描述", content[0].jsonObject["text"]!!.jsonPrimitive.content)
            assertEquals("image_url", content[1].jsonObject["type"]!!.jsonPrimitive.content)
            assertEquals(
                "data:image/png;base64,AQID",
                content[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content,
            )
        }
    }

    @Test
    fun `解析纯文本 content 响应`() = runTest {
        withServer(
            captured = CopyOnWriteArrayList(),
            responseBody = """{"choices":[{"message":{"role":"assistant","content":"你好"},"finish_reason":"stop"}]}""",
        ) { baseUrl ->
            val client = OpenAiCompatibleLlmClient(baseUrl, "test-key", "test-model")

            val response = client.complete(LlmRequest(messages = listOf(LlmMessage("user", "hi"))))

            assertEquals("你好", response.message.content)
            assertEquals("stop", response.finishReason)
            assertTrue(response.message.toolCalls.isEmpty())
        }
    }

    @Test
    fun `解析对象形式的工具参数`() = runTest {
        withServer(
            captured = CopyOnWriteArrayList(),
            responseBody = """
                {"choices":[{"message":{"role":"assistant","tool_calls":[
                {"id":"c1","type":"function","function":
                {"name":"play","arguments":{"keyword":"庆余年"}}}]}}]}
            """.trimIndent(),
        ) { baseUrl ->
            val client = OpenAiCompatibleLlmClient(baseUrl, "test-key", "test-model")

            val response = client.complete(LlmRequest(messages = listOf(LlmMessage("user", "hi"))))

            assertTrue(response.message.toolCalls.single().argumentsJson.contains("庆余年"))
        }
    }

    @Test
    fun `请求可以包含 assistant 工具调用和 tool 结果`() = runTest {
        val captured = CopyOnWriteArrayList<CapturedRequest>()
        withServer(
            captured = captured,
            responseBody = """{"choices":[{"message":{"content":"完成"}}]}""",
        ) { baseUrl ->
            val client = OpenAiCompatibleLlmClient(baseUrl, "test-key", "test-model")
            client.complete(
                LlmRequest(
                    messages = listOf(
                        LlmMessage("user", "目标"),
                        LlmMessage(
                            role = "assistant",
                            toolCalls = listOf(LlmToolCall("c1", "tap", "{}")),
                        ),
                        LlmMessage(role = "tool", content = "已点击", toolCallId = "c1"),
                    ),
                ),
            )

            val body = captured.single().body
            assertTrue(body.contains("tool_calls"))
            assertTrue(body.contains("tool_call_id"))
        }
    }

    @Test
    fun `401 映射为 UNAUTHORIZED`() = runTest {
        withServer(
            captured = CopyOnWriteArrayList(),
            responseBody = """{"error":{"message":"bad key"}}""",
            responseStatus = 401,
        ) { baseUrl ->
            val client = OpenAiCompatibleLlmClient(baseUrl, "test-key", "test-model")

            val error = assertFailsWith<LlmException> {
                client.complete(LlmRequest(messages = listOf(LlmMessage("user", "hi"))))
            }

            assertEquals(LlmErrorCode.UNAUTHORIZED, error.errorCode)
        }
    }

    @Test
    fun `400 且提示不支持工具调用时映射为 TOOL_CALL_UNSUPPORTED`() = runTest {
        withServer(
            captured = CopyOnWriteArrayList(),
            responseBody = """{"error":{"message":"tools is not supported"}}""",
            responseStatus = 400,
        ) { baseUrl ->
            val client = OpenAiCompatibleLlmClient(baseUrl, "test-key", "test-model")

            val error = assertFailsWith<LlmException> {
                client.complete(
                    LlmRequest(
                        messages = listOf(LlmMessage("user", "hi")),
                        tools = listOf(LlmTool("tap", "点击", """{"type":"object"}""")),
                    ),
                )
            }

            assertEquals(LlmErrorCode.TOOL_CALL_UNSUPPORTED, error.errorCode)
        }
    }

    @Test
    fun `5xx 映射为 BAD_RESPONSE`() = runTest {
        withServer(
            captured = CopyOnWriteArrayList(),
            responseBody = "service unavailable",
            responseStatus = 503,
        ) { baseUrl ->
            val client = OpenAiCompatibleLlmClient(baseUrl, "test-key", "test-model")

            val error = assertFailsWith<LlmException> {
                client.complete(LlmRequest(messages = listOf(LlmMessage("user", "hi"))))
            }

            assertEquals(LlmErrorCode.BAD_RESPONSE, error.errorCode)
        }
    }

    @Test
    fun `超大响应被拒绝`() = runTest {
        val huge = "x".repeat(OpenAiCompatibleLlmClient.MAX_RESPONSE_BYTES + 16)
        withServer(
            captured = CopyOnWriteArrayList(),
            responseBody = """{"choices":[{"message":{"content":"$huge"}}]}""",
        ) { baseUrl ->
            val client = OpenAiCompatibleLlmClient(baseUrl, "test-key", "test-model")

            val error = assertFailsWith<LlmException> {
                client.complete(LlmRequest(messages = listOf(LlmMessage("user", "hi"))))
            }

            assertEquals(LlmErrorCode.BAD_RESPONSE, error.errorCode)
            assertTrue(error.message!!.contains("过大"))
        }
    }

    @Test
    fun `无法解析的响应映射为 BAD_RESPONSE`() = runTest {
        withServer(
            captured = CopyOnWriteArrayList(),
            responseBody = "not-json",
        ) { baseUrl ->
            val client = OpenAiCompatibleLlmClient(baseUrl, "test-key", "test-model")

            val error = assertFailsWith<LlmException> {
                client.complete(LlmRequest(messages = listOf(LlmMessage("user", "hi"))))
            }

            assertEquals(LlmErrorCode.BAD_RESPONSE, error.errorCode)
        }
    }

    @Test
    fun `choices 中的 null 映射为 BAD_RESPONSE`() = runTest {
        withServer(
            captured = CopyOnWriteArrayList(),
            responseBody = """{"choices":[null]}""",
        ) { baseUrl ->
            val client = OpenAiCompatibleLlmClient(baseUrl, "test-key", "test-model")

            val error = assertFailsWith<LlmException> {
                client.complete(LlmRequest(messages = listOf(LlmMessage("user", "hi"))))
            }

            assertEquals(LlmErrorCode.BAD_RESPONSE, error.errorCode)
        }
    }

    @Test
    fun `非对象 tool_calls 元素会被安全跳过`() = runTest {
        withServer(
            captured = CopyOnWriteArrayList(),
            responseBody = """
                {"choices":[{"message":{"content":"执行","tool_calls":[42,"坏数据"]}}]}
            """.trimIndent(),
        ) { baseUrl ->
            val client = OpenAiCompatibleLlmClient(baseUrl, "test-key", "test-model")

            val response = client.complete(LlmRequest(messages = listOf(LlmMessage("user", "hi"))))

            assertEquals("执行", response.message.content)
            assertTrue(response.message.toolCalls.isEmpty())
        }
    }

    @Test
    fun `重定向不跟随且映射为 BAD_RESPONSE`() = runTest {
        val captured = CopyOnWriteArrayList<CapturedRequest>()
        withServer(
            captured = captured,
            responseBody = "",
            responseStatus = 302,
        ) { baseUrl ->
            val client = OpenAiCompatibleLlmClient(baseUrl, "test-key", "test-model")

            val error = assertFailsWith<LlmException> {
                client.complete(LlmRequest(messages = listOf(LlmMessage("user", "hi"))))
            }

            assertEquals(LlmErrorCode.BAD_RESPONSE, error.errorCode)
        }

        assertEquals(1, captured.size)
    }

    @Test
    fun `读取超时映射为 TIMEOUT`() = runTest {
        withServer(
            captured = CopyOnWriteArrayList(),
            responseBody = """{"choices":[{"message":{"content":"慢"}}]}""",
            delayMs = 2_000L,
        ) { baseUrl ->
            val client = OpenAiCompatibleLlmClient(
                baseUrl = baseUrl,
                apiKey = "test-key",
                model = "test-model",
                readTimeoutMs = 200,
            )

            val error = assertFailsWith<LlmException> {
                client.complete(LlmRequest(messages = listOf(LlmMessage("user", "hi"))))
            }

            assertEquals(LlmErrorCode.TIMEOUT, error.errorCode)
        }
    }

    @Test
    fun `日志不包含 API Key`() = runTest {
        val logger = Logger.getLogger(OpenAiCompatibleLlmClient::class.java.name)
        val previousLevel = logger.level
        logger.level = java.util.logging.Level.INFO
        val records = CopyOnWriteArrayList<String>()
        val handler = object : Handler() {
            override fun publish(record: LogRecord) {
                records += record.message
            }

            override fun flush() = Unit
            override fun close() = Unit
        }
        logger.addHandler(handler)
        try {
            withServer(
                captured = CopyOnWriteArrayList(),
                responseBody = """{"choices":[{"message":{"content":"完成"}}]}""",
            ) { baseUrl ->
                val client = OpenAiCompatibleLlmClient(baseUrl, "super-secret-key", "test-model")
                client.complete(LlmRequest(messages = listOf(LlmMessage("user", "hi"))))
            }
        } finally {
            logger.removeHandler(handler)
            logger.level = previousLevel
        }

        assertTrue(records.isNotEmpty())
        assertFalse(records.any { it.contains("super-secret-key") })
        assertTrue(records.any { it.contains("LLM 请求完成") })
    }

    @Test
    fun `非法 base url、空模型或非法超时时构造失败`() {
        assertFailsWith<IllegalArgumentException> {
            OpenAiCompatibleLlmClient("ftp://example.test", "key", "model")
        }
        assertFailsWith<IllegalArgumentException> {
            OpenAiCompatibleLlmClient("http://example.test", "key", " ")
        }
        assertFailsWith<IllegalArgumentException> {
            OpenAiCompatibleLlmClient("http://example.test", "key", "model", connectTimeoutMs = 0)
        }
        assertFailsWith<IllegalArgumentException> {
            OpenAiCompatibleLlmClient("http://example.test", "key", "model", readTimeoutMs = 0)
        }
    }

    @Test
    fun `本地端点空 Key 时不发送 Authorization 头`() = runTest {
        val captured = CopyOnWriteArrayList<CapturedRequest>()
        withServer(
            captured = captured,
            responseBody = """{"choices":[{"message":{"content":"ok"}}]}""",
        ) { baseUrl ->
            val client = OpenAiCompatibleLlmClient(baseUrl, "", "test-model")

            client.complete(LlmRequest(messages = listOf(LlmMessage("user", "hi"))))
        }

        assertNull(captured.single().authorization)
    }

    private suspend fun withServer(
        captured: MutableList<CapturedRequest>,
        responseBody: String,
        responseStatus: Int = 200,
        delayMs: Long = 0L,
        block: suspend (String) -> Unit,
    ) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/chat/completions") { exchange ->
            val body = exchange.requestBody.bufferedReader().use { it.readText() }
            captured += CapturedRequest(
                method = exchange.requestMethod,
                path = exchange.requestURI.path,
                authorization = exchange.requestHeaders.getFirst("Authorization"),
                body = body,
            )
            if (delayMs > 0) {
                Thread.sleep(delayMs)
            }
            runCatching { respond(exchange, responseStatus, responseBody) }
        }
        server.start()
        try {
            block("http://127.0.0.1:${server.address.port}/v1")
        } finally {
            server.stop(0)
        }
    }

    private fun respond(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private data class CapturedRequest(
        val method: String,
        val path: String,
        val authorization: String?,
        val body: String,
    )
}
