package com.ohmytv.core.search

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class HttpUrlConnectionSearchTransportTest {
    @Test
    fun `以 UTF-8 表单 POST 关键词并返回 ok`() = runBlocking {
        var method = ""
        var contentType = ""
        var body = ""

        withServer({ exchange ->
            method = exchange.requestMethod
            contentType = exchange.requestHeaders.getFirst("Content-Type").orEmpty()
            body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            exchange.respond(200, "ok")
        }) { url ->
            val response = HttpUrlConnectionSearchTransport()
                .postForm(url, mapOf("do" to "search", "word" to "庆余年"))

            assertEquals(200, response.statusCode)
            assertEquals("ok", response.body)
            assertEquals("POST", method)
            assertTrue(contentType.contains("application/x-www-form-urlencoded", ignoreCase = true))
            assertTrue(contentType.contains("charset=UTF-8", ignoreCase = true))
            assertEquals("do=search&word=%E5%BA%86%E4%BD%99%E5%B9%B4", body)
        }
    }

    @Test
    fun `非 2xx 响应返回状态码和响应体`() = runBlocking {
        withServer({ exchange ->
            exchange.respond(500, "boom")
        }) { url ->
            val response = HttpUrlConnectionSearchTransport().postForm(url, mapOf("do" to "search", "word" to "x"))

            assertEquals(500, response.statusCode)
            assertEquals("boom", response.body)
        }
    }

    @Test
    fun `读取超时映射为结构化超时错误`() = runBlocking {
        withServer({ exchange ->
            Thread.sleep(500L)
            runCatching { exchange.respond(200, "ok") }
        }) { url ->
            val transport = HttpUrlConnectionSearchTransport(connectTimeoutMs = 1_000, readTimeoutMs = 100)

            val error = assertFailsWith<SearchTransportException> {
                transport.postForm(url, mapOf("do" to "search", "word" to "庆余年"))
            }

            assertEquals(SearchTransportError.TIMEOUT, error.error)
        }
    }

    @Test
    fun `连接被拒绝映射为结构化错误`() = runBlocking {
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val transport = HttpUrlConnectionSearchTransport(connectTimeoutMs = 500, readTimeoutMs = 500)

        val error = assertFailsWith<SearchTransportException> {
            transport.postForm("http://127.0.0.1:$port/action", mapOf("do" to "search", "word" to "x"))
        }

        assertEquals(SearchTransportError.CONNECTION_REFUSED, error.error)
    }

    @Test
    fun `非法地址映射为网络错误`() = runBlocking {
        val error = assertFailsWith<SearchTransportException> {
            HttpUrlConnectionSearchTransport().postForm("not-a-url", mapOf("do" to "search"))
        }

        assertEquals(SearchTransportError.NETWORK, error.error)
    }

    @Test
    fun `响应体按上限截断`() = runBlocking {
        withServer({ exchange -> exchange.respond(200, "ok-extra") }) { url ->
            val response = HttpUrlConnectionSearchTransport(maxBodyChars = 2)
                .postForm(url, mapOf("do" to "search", "word" to "x"))

            assertEquals("ok", response.body)
        }
    }

    @Test
    fun `非法超时配置被拒绝`() {
        assertFailsWith<IllegalArgumentException> {
            HttpUrlConnectionSearchTransport(connectTimeoutMs = 0)
        }
        assertFailsWith<IllegalArgumentException> {
            HttpUrlConnectionSearchTransport(readTimeoutMs = 0)
        }
        assertFailsWith<IllegalArgumentException> {
            HttpUrlConnectionSearchTransport(maxBodyChars = 0)
        }
    }

    private suspend fun withServer(
        handler: (HttpExchange) -> Unit,
        block: suspend (String) -> Unit,
    ) {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        server.createContext("/action") { exchange ->
            runCatching { handler(exchange) }
            runCatching { exchange.close() }
        }
        server.executor = Executors.newSingleThreadExecutor()
        server.start()
        try {
            block("http://127.0.0.1:${server.address.port}/action")
        } finally {
            server.stop(0)
        }
    }

    private fun HttpExchange.respond(statusCode: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        sendResponseHeaders(statusCode, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }
}
