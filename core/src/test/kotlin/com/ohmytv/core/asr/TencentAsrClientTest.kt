package com.ohmytv.core.asr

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
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 腾讯云一句话识别客户端测试：覆盖请求构造、TC3 签名、错误映射与脱敏。 */
class TencentAsrClientTest {

    private val secretId = "AKIDTEST0001"
    private val secretKey = "TESTKEY0001"

    @Test
    fun `识别成功返回文字并携带官方请求头`() = runTest {
        val transport = FakeTransport()
        transport.respond(200, successBody("搜索庆余年并播放第一集"))

        val result = client(transport = transport).recognize(AsrRequest(byteArrayOf(1, 2, 3)))

        assertEquals("搜索庆余年并播放第一集", result.text)
        val request = transport.singleRequest()
        assertEquals("https://asr.tencentcloudapi.com/", request.url)
        assertEquals("POST", request.method)
        assertEquals("application/json; charset=utf-8", request.headers["Content-Type"])
        assertEquals("SentenceRecognition", request.headers["X-TC-Action"])
        assertEquals("2019-06-14", request.headers["X-TC-Version"])
        assertEquals("ap-guangzhou", request.headers["X-TC-Region"])
        assertTrue(request.headers.containsKey("X-TC-Timestamp"))
        assertTrue(request.headers.getValue("Authorization").startsWith("TC3-HMAC-SHA256 "))
    }

    @Test
    fun `请求体符合一句话识别 PCM 数据模式`() = runTest {
        val transport = FakeTransport()
        transport.respond(200, successBody("你好"))

        client(transport = transport).recognize(AsrRequest(byteArrayOf(1, 2, 3)))

        val body = transport.singleRequest().body.decodeToString()
        assertEquals(
            """{"EngSerViceType":"16k_zh","SourceType":1,"VoiceFormat":"pcm","Data":"AQID","DataLen":3}""",
            body,
        )
    }

    @Test
    fun `签名与 TC3-HMAC-SHA256 已知向量一致`() = runTest {
        val transport = FakeTransport()
        transport.respond(200, successBody("你好"))

        client(
            transport = transport,
            timestampProvider = { 1_700_000_000L },
        ).recognize(AsrRequest(byteArrayOf(1, 2, 3)))

        val authorization = transport.singleRequest().headers.getValue("Authorization")
        assertEquals(
            "TC3-HMAC-SHA256 Credential=$secretId/2023-11-14/asr/tc3_request, " +
                "SignedHeaders=content-type;host, " +
                "Signature=b1c56c3be788a2c95cfa6c960c2e3d245a0e21e429612123b80cb5230eb32d03",
            authorization,
        )
    }

    @Test
    fun `未配置密钥返回 NOT_CONFIGURED`() = runTest {
        val error = assertFailsWith<AsrException> {
            client(credentials = { null }).recognize(AsrRequest(byteArrayOf(1)))
        }

        assertEquals(AsrErrorCode.NOT_CONFIGURED, error.errorCode)
    }

    @Test
    fun `仅填写一个密钥视为未配置`() = runTest {
        val error = assertFailsWith<AsrException> {
            client(credentials = { AsrConfig(secretId = secretId) })
                .recognize(AsrRequest(byteArrayOf(1)))
        }

        assertEquals(AsrErrorCode.NOT_CONFIGURED, error.errorCode)
    }

    @Test
    fun `非 tencent provider 返回 UNSUPPORTED_PROVIDER`() = runTest {
        val error = assertFailsWith<AsrException> {
            client(
                credentials = {
                    AsrConfig(provider = "xfyun", secretId = secretId, secretKey = secretKey)
                },
            ).recognize(AsrRequest(byteArrayOf(1)))
        }

        assertEquals(AsrErrorCode.UNSUPPORTED_PROVIDER, error.errorCode)
    }

    @Test
    fun `腾讯云认证失败映射为 UNAUTHORIZED`() = runTest {
        assertErrorCode("AuthFailure.SignatureFailure", AsrErrorCode.UNAUTHORIZED)
    }

    @Test
    fun `认证失败保留上游错误码供排障`() = runTest {
        val transport = FakeTransport()
        transport.respond(
            200,
            """{"Response":{"Error":{"Code":"AuthFailure.SignatureFailure","Message":"bad signature"},"RequestId":"req-1"}}""",
        )

        val error = assertFailsWith<AsrException> {
            client(transport = transport).recognize(AsrRequest(byteArrayOf(1)))
        }

        assertEquals(AsrErrorCode.UNAUTHORIZED, error.errorCode)
        assertEquals("AuthFailure.SignatureFailure", error.rawCode)
    }

    @Test
    fun `腾讯云参数错误映射为 INVALID_ARGUMENT`() = runTest {
        assertErrorCode("InvalidParameter.EngineModelTypeInvalid", AsrErrorCode.INVALID_ARGUMENT)
    }

    @Test
    fun `腾讯云限流映射为 RATE_LIMITED`() = runTest {
        assertErrorCode("LimitExceeded.RequestLimitExceeded", AsrErrorCode.RATE_LIMITED)
    }

    @Test
    fun `腾讯云端内部错误映射为 SERVER_ERROR`() = runTest {
        assertErrorCode("InternalError.InternalFailure", AsrErrorCode.SERVER_ERROR)
    }

    @Test
    fun `未知腾讯云错误码按服务端错误处理`() = runTest {
        assertErrorCode("FailedOperation.Unknown", AsrErrorCode.SERVER_ERROR)
    }

    @Test
    fun `无错误体的 HTTP 状态映射错误码`() = runTest {
        val cases = mapOf(
            401 to AsrErrorCode.UNAUTHORIZED,
            429 to AsrErrorCode.RATE_LIMITED,
            400 to AsrErrorCode.INVALID_ARGUMENT,
            500 to AsrErrorCode.SERVER_ERROR,
        )

        cases.forEach { (status, expected) ->
            val transport = FakeTransport()
            transport.respond(status, "{}")
            val error = assertFailsWith<AsrException> {
                client(transport = transport).recognize(AsrRequest(byteArrayOf(1)))
            }
            assertEquals(expected, error.errorCode, "HTTP $status 应映射为 $expected")
        }
    }

    @Test
    fun `非法 JSON 响应返回 BAD_RESPONSE`() = runTest {
        val transport = FakeTransport()
        transport.respond(200, "not-json")

        val error = assertFailsWith<AsrException> {
            client(transport = transport).recognize(AsrRequest(byteArrayOf(1)))
        }

        assertEquals(AsrErrorCode.BAD_RESPONSE, error.errorCode)
    }

    @Test
    fun `空识别结果按空文本成功返回`() = runTest {
        val transport = FakeTransport()
        transport.respond(200, """{"Response":{"Result":"","RequestId":"req-1"}}""")

        val result = client(transport = transport).recognize(AsrRequest(byteArrayOf(1)))

        assertEquals("", result.text)
    }

    @Test
    fun `传输层超时映射为 TIMEOUT`() = runTest {
        val transport = FakeTransport()
        transport.failWith(java.net.SocketTimeoutException("timeout"))

        val error = assertFailsWith<AsrException> {
            client(transport = transport).recognize(AsrRequest(byteArrayOf(1)))
        }

        assertEquals(AsrErrorCode.TIMEOUT, error.errorCode)
    }

    @Test
    fun `传输层 IO 异常映射为 NETWORK`() = runTest {
        val transport = FakeTransport()
        transport.failWith(java.io.IOException("unreachable"))

        val error = assertFailsWith<AsrException> {
            client(transport = transport).recognize(AsrRequest(byteArrayOf(1)))
        }

        assertEquals(AsrErrorCode.NETWORK, error.errorCode)
    }

    @Test
    fun `日志与异常不包含密钥明文`() = runTest {
        val logger = Logger.getLogger(TencentAsrClient::class.java.name)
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
            val transport = FakeTransport()
            transport.respond(
                401,
                """{"Response":{"Error":{"Code":"AuthFailure.SignatureFailure","Message":"bad key"},"RequestId":"req-1"}}""",
            )
            assertFailsWith<AsrException> {
                client(transport = transport).recognize(AsrRequest(byteArrayOf(1)))
            }
        } finally {
            logger.removeHandler(handler)
            logger.level = previousLevel
        }

        assertFalse(records.any { it.contains(secretId) })
        assertFalse(records.any { it.contains(secretKey) })
        assertFalse(records.any { it.contains("bad key") })
    }

    @Test
    fun `默认 HttpURLConnection 通道按官方格式发送请求`() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val received = CopyOnWriteArrayList<RecordedHttp>()
        server.createContext("/") { exchange ->
            val body = exchange.requestBody.readBytes()
            received += RecordedHttp(
                method = exchange.requestMethod,
                path = exchange.requestURI.path,
                contentType = exchange.requestHeaders.getFirst("Content-Type"),
                action = exchange.requestHeaders.getFirst("X-TC-Action"),
                version = exchange.requestHeaders.getFirst("X-TC-Version"),
                region = exchange.requestHeaders.getFirst("X-TC-Region"),
                authorization = exchange.requestHeaders.getFirst("Authorization"),
                body = body.decodeToString(),
            )
            respond(exchange, 200, successBody("识别成功"))
        }
        server.start()
        try {
            val endpoint = "127.0.0.1:${server.address.port}"
            val result = client(
                endpoint = endpoint,
                scheme = "http",
                timestampProvider = { 1_700_000_000L },
                transport = HttpURLConnectionAsrTransport(),
            ).recognize(AsrRequest(byteArrayOf(1, 2, 3)))

            assertEquals("识别成功", result.text)
            val recorded = received.single()
            assertEquals("POST", recorded.method)
            assertEquals("/", recorded.path)
            assertEquals("application/json; charset=utf-8", recorded.contentType)
            assertEquals("SentenceRecognition", recorded.action)
            assertEquals("2019-06-14", recorded.version)
            assertEquals(
                """{"EngSerViceType":"16k_zh","SourceType":1,"VoiceFormat":"pcm","Data":"AQID","DataLen":3}""",
                recorded.body,
            )
        } finally {
            server.stop(0)
        }
    }

    private fun assertErrorCode(tencentCode: String, expected: AsrErrorCode) = runTest {
        val transport = FakeTransport()
        transport.respond(
            400,
            """{"Response":{"Error":{"Code":"$tencentCode","Message":"上游消息"},"RequestId":"req-1"}}""",
        )

        val error = assertFailsWith<AsrException> {
            client(transport = transport).recognize(AsrRequest(byteArrayOf(1)))
        }

        assertEquals(expected, error.errorCode)
    }

    private fun client(
        credentials: () -> AsrConfig? = { AsrConfig(secretId = secretId, secretKey = secretKey) },
        transport: AsrHttpTransport = FakeTransport(),
        endpoint: String = TencentAsrClient.DEFAULT_ENDPOINT,
        scheme: String = "https",
        timestampProvider: () -> Long = { System.currentTimeMillis() / 1_000L },
    ): TencentAsrClient = TencentAsrClient(
        credentials = credentials,
        endpoint = endpoint,
        scheme = scheme,
        timestampProvider = timestampProvider,
        transport = transport,
    )

    private fun successBody(text: String): String =
        """{"Response":{"Result":"$text","AudioDuration":1200,"RequestId":"req-ok"}}"""

    private fun respond(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private class FakeTransport : AsrHttpTransport {
        private val captured = mutableListOf<CapturedRequest>()
        private var response: AsrHttpResponse? = null
        private var failure: Throwable? = null

        fun respond(statusCode: Int, body: String) {
            response = AsrHttpResponse(statusCode, body.toByteArray(Charsets.UTF_8))
        }

        fun failWith(error: Throwable) {
            failure = error
        }

        fun singleRequest(): CapturedRequest = captured.single()

        override suspend fun post(
            url: String,
            headers: Map<String, String>,
            body: ByteArray,
        ): AsrHttpResponse {
            captured += CapturedRequest(url, "POST", headers, body)
            failure?.let { throw it }
            return response ?: error("FakeTransport 没有预设响应")
        }
    }

    private class CapturedRequest(
        val url: String,
        val method: String,
        val headers: Map<String, String>,
        val body: ByteArray,
    )

    private class RecordedHttp(
        val method: String,
        val path: String,
        val contentType: String?,
        val action: String?,
        val version: String?,
        val region: String?,
        val authorization: String?,
        val body: String,
    )
}
