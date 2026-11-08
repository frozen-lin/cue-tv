package com.ohmytv.core.settings

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LlmConfigTesterTest {

    @Test
    fun `模型和工具调用可用时测试成功`() = runTest {
        withServer(responseStatus = 200, responseBody = CHAT_RESPONSE) { baseUrl ->
            val result = tester().test(settings(baseUrl))

            assertTrue(result.success)
        }
    }

    @Test
    fun `本地端点空 Key 测试成功`() = runTest {
        withServer(responseStatus = 200, responseBody = CHAT_RESPONSE) { baseUrl ->
            val result = tester().test(
                LlmSettings("$baseUrl/v1", "", "test-model"),
            )

            assertTrue(result.success)
        }
    }

    @Test
    fun `401 映射为认证失败`() = runTest {
        withServer(responseStatus = 401, responseBody = """{"error":{"message":"bad key"}}""") { baseUrl ->
            val result = tester().test(settings(baseUrl))

            assertFalse(result.success)
            assertEquals(LlmTestErrorCode.UNAUTHORIZED, result.code)
            assertTrue(result.message!!.contains("401"))
        }
    }

    @Test
    fun `400 且提示不支持工具调用时返回明确错误`() = runTest {
        withServer(
            responseStatus = 400,
            responseBody = """{"error":{"message":"tools is not supported"}}""",
        ) { baseUrl ->
            val result = tester().test(settings(baseUrl))

            assertFalse(result.success)
            assertEquals(LlmTestErrorCode.TOOL_CALL_UNSUPPORTED, result.code)
            assertTrue(result.message!!.contains("工具调用"))
        }
    }

    @Test
    fun `读取超时返回超时错误`() = runTest {
        withServer(
            responseStatus = 200,
            responseBody = CHAT_RESPONSE,
            delayMs = 2_000L,
        ) { baseUrl ->
            val result = tester(readTimeoutMs = 200).test(settings(baseUrl))

            assertFalse(result.success)
            assertEquals(LlmTestErrorCode.TIMEOUT, result.code)
            assertTrue(result.message!!.contains("超时"))
        }
    }

    @Test
    fun `连接失败返回网络错误`() = runTest {
        val result = tester(connectTimeoutMs = 200)
            .test(LlmSettings("http://127.0.0.1:1/v1", "sk-test-key", "test-model"))

        assertFalse(result.success)
        assertEquals(LlmTestErrorCode.NETWORK, result.code)
    }

    @Test
    fun `测试日志不包含 API Key`() = runTest {
        val logger = Logger.getLogger(OpenAiCompatibleConfigTester::class.java.name)
        val previousLevel = logger.level
        logger.level = Level.INFO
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
            withServer(responseStatus = 200, responseBody = CHAT_RESPONSE) { baseUrl ->
                tester().test(LlmSettings(baseUrl, "super-secret-key", "test-model"))
            }
        } finally {
            logger.removeHandler(handler)
            logger.level = previousLevel
        }

        assertFalse(records.any { it.contains("super-secret-key") })
    }

    private fun tester(
        connectTimeoutMs: Int = 2_000,
        readTimeoutMs: Int = 2_000,
    ): OpenAiCompatibleConfigTester = OpenAiCompatibleConfigTester(
        connectTimeoutMs = connectTimeoutMs,
        readTimeoutMs = readTimeoutMs,
    )

    private fun settings(baseUrl: String): LlmSettings =
        LlmSettings("$baseUrl/v1", "sk-test-key", "test-model")

    private suspend fun withServer(
        responseStatus: Int,
        responseBody: String,
        delayMs: Long = 0L,
        block: suspend (String) -> Unit,
    ) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/chat/completions") { exchange ->
            exchange.requestBody.bufferedReader().use { it.readText() }
            if (delayMs > 0) {
                Thread.sleep(delayMs)
            }
            runCatching { respond(exchange, responseStatus, responseBody) }
        }
        server.start()
        try {
            block("http://127.0.0.1:${server.address.port}")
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

    private companion object {
        const val CHAT_RESPONSE =
            """{"choices":[{"message":{"role":"assistant","content":"ok"}}]}"""
    }
}
