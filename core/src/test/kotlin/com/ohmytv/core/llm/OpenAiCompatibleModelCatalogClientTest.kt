package com.ohmytv.core.llm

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
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OpenAiCompatibleModelCatalogClientTest {

    @Test
    fun `GET models 只解析 data 中的 id 并发送 Bearer`() = runTest {
        StubServer {
            StubResponse(
                status = 200,
                body = """
                    {"object":"list","data":[
                      {"id":"model-a","object":"model","owned_by":"vendor"},
                      {"id":"model-b"},
                      {"id":" model-c "},
                      {"id":"  "},
                      {"object":"model"},
                      42,
                      null
                    ]}
                """.trimIndent(),
            )
        }.use { server ->
            val client = OpenAiCompatibleModelCatalogClient()

            val models = client.listModels(
                ModelCatalogRequest(endpoint = "${server.baseUrl}/v1", apiKey = "test-key"),
            )

            assertEquals(listOf("model-a", "model-b", "model-c"), models)
            val request = server.requests.single()
            assertEquals("GET", request.method)
            assertEquals("/v1/models", request.path)
            assertEquals("Bearer test-key", request.authorization)
        }
    }

    @Test
    fun `本地端点空 Key 时不发送 Authorization`() = runTest {
        StubServer { StubResponse(200, """{"data":[{"id":"local-model"}]}""") }.use { server ->
            val client = OpenAiCompatibleModelCatalogClient()

            client.listModels(ModelCatalogRequest("${server.baseUrl}/v1", apiKey = ""))

            assertNull(server.requests.single().authorization)
        }
    }

    @Test
    fun `401 映射为 UNAUTHORIZED`() = runTest {
        StubServer { StubResponse(401, """{"error":{"message":"bad key"}}""") }.use { server ->
            val client = OpenAiCompatibleModelCatalogClient()

            val error = assertFailsWith<ModelCatalogException> {
                client.listModels(ModelCatalogRequest("${server.baseUrl}/v1", "bad-key"))
            }

            assertEquals(ModelCatalogErrorCode.UNAUTHORIZED, error.errorCode)
        }
    }

    @Test
    fun `读取超时映射为 TIMEOUT`() = runTest {
        StubServer { StubResponse(200, """{"data":[{"id":"slow"}]}""", delayMs = 2_000L) }
            .use { server ->
                val client = OpenAiCompatibleModelCatalogClient(readTimeoutMs = 200)

                val error = assertFailsWith<ModelCatalogException> {
                    client.listModels(ModelCatalogRequest("${server.baseUrl}/v1", "key"))
                }

                assertEquals(ModelCatalogErrorCode.TIMEOUT, error.errorCode)
            }
    }

    @Test
    fun `非法 JSON 映射为 BAD_RESPONSE`() = runTest {
        StubServer { StubResponse(200, "not-json") }.use { server ->
            val client = OpenAiCompatibleModelCatalogClient()

            val error = assertFailsWith<ModelCatalogException> {
                client.listModels(ModelCatalogRequest("${server.baseUrl}/v1", "key"))
            }

            assertEquals(ModelCatalogErrorCode.BAD_RESPONSE, error.errorCode)
            assertTrue(error.message!!.contains("JSON"))
        }
    }

    @Test
    fun `缺少 data 映射为 BAD_RESPONSE`() = runTest {
        StubServer { StubResponse(200, """{"object":"list"}""") }.use { server ->
            val client = OpenAiCompatibleModelCatalogClient()

            val error = assertFailsWith<ModelCatalogException> {
                client.listModels(ModelCatalogRequest("${server.baseUrl}/v1", "key"))
            }

            assertEquals(ModelCatalogErrorCode.BAD_RESPONSE, error.errorCode)
            assertTrue(error.message!!.contains("data"))
        }
    }

    @Test
    fun `空模型列表映射为 EMPTY_CATALOG`() = runTest {
        StubServer { StubResponse(200, """{"data":[]}""") }.use { server ->
            val client = OpenAiCompatibleModelCatalogClient()

            val error = assertFailsWith<ModelCatalogException> {
                client.listModels(ModelCatalogRequest("${server.baseUrl}/v1", "key"))
            }

            assertEquals(ModelCatalogErrorCode.EMPTY_CATALOG, error.errorCode)
            assertTrue(error.message!!.contains("手动输入"))
        }
    }

    @Test
    fun `超大响应被拒绝`() = runTest {
        val huge = "x".repeat(OpenAiCompatibleModelCatalogClient.MAX_RESPONSE_BYTES + 16)
        StubServer {
            StubResponse(200, """{"data":[{"id":"$huge"}]}""")
        }.use { server ->
            val client = OpenAiCompatibleModelCatalogClient()

            val error = assertFailsWith<ModelCatalogException> {
                client.listModels(ModelCatalogRequest("${server.baseUrl}/v1", "key"))
            }

            assertEquals(ModelCatalogErrorCode.TOO_LARGE, error.errorCode)
            assertTrue(error.message!!.contains("过大"))
        }
    }

    @Test
    fun `重定向不跟随且映射为 BAD_RESPONSE`() = runTest {
        StubServer {
            StubResponse(
                status = 302,
                body = "",
                location = "https://evil.example.test/models",
            )
        }.use { server ->
            val client = OpenAiCompatibleModelCatalogClient()

            val error = assertFailsWith<ModelCatalogException> {
                client.listModels(ModelCatalogRequest("${server.baseUrl}/v1", "key"))
            }

            assertEquals(ModelCatalogErrorCode.BAD_RESPONSE, error.errorCode)
            assertTrue(error.message!!.contains("重定向"))
            assertEquals(1, server.requests.size)
        }
    }

    @Test
    fun `5xx 映射为 BAD_RESPONSE`() = runTest {
        StubServer { StubResponse(503, "unavailable") }.use { server ->
            val client = OpenAiCompatibleModelCatalogClient()

            val error = assertFailsWith<ModelCatalogException> {
                client.listModels(ModelCatalogRequest("${server.baseUrl}/v1", "key"))
            }

            assertEquals(ModelCatalogErrorCode.BAD_RESPONSE, error.errorCode)
        }
    }

    @Test
    fun `硅基流动请求附带 sub_type=chat`() = runTest {
        StubServer { StubResponse(200, """{"data":[{"id":"chat-model"}]}""") }.use { server ->
            val client = OpenAiCompatibleModelCatalogClient()

            client.listModels(
                ModelCatalogRequest(
                    endpoint = "${server.baseUrl}/v1",
                    apiKey = "key",
                    providerId = ModelCatalogProviders.SILICONFLOW,
                ),
            )

            val query = server.requests.single().query.orEmpty()
            assertTrue(query.contains("sub_type=chat"))
        }
    }

    @Test
    fun `智谱直接返回手动输入错误且不发请求`() = runTest {
        StubServer { StubResponse(200, """{"data":[{"id":"glm"}]}""") }.use { server ->
            val client = OpenAiCompatibleModelCatalogClient()

            val error = assertFailsWith<ModelCatalogException> {
                client.listModels(
                    ModelCatalogRequest(
                        endpoint = "${server.baseUrl}/api/paas/v4",
                        apiKey = "key",
                        providerId = ModelCatalogProviders.ZHIPU,
                    ),
                )
            }

            assertEquals(ModelCatalogErrorCode.MANUAL_INPUT_REQUIRED, error.errorCode)
            assertTrue(error.message!!.contains("手动输入"))
            assertTrue(server.requests.isEmpty())
        }
    }

    @Test
    fun `DashScope 兼容接口失败后回退原生接口并分页`() = runTest {
        val compatible = StubServer { StubResponse(404, "not found") }
        val native = StubServer { request ->
            val page = request.query.orEmpty()
                .substringAfter("page_no=", "1")
                .substringBefore('&')
            when (page) {
                "1" -> StubResponse(
                    200,
                    """{"output":{"total":2,"models":[{"model":"qwen-plus"}]}}""",
                )

                else -> StubResponse(
                    200,
                    """{"output":{"total":2,"models":[{"model":"qwen-max"}]}}""",
                )
            }
        }
        try {
            val client = OpenAiCompatibleModelCatalogClient(
                dashScopeNativeEndpoint = DashScopeNativeEndpointResolver { _, _ ->
                    "${native.baseUrl}/api/v1/models"
                },
            )

            val models = client.listModels(
                ModelCatalogRequest(
                    endpoint = "${compatible.baseUrl}/compatible-mode/v1",
                    apiKey = "key",
                    providerId = ModelCatalogProviders.DASHSCOPE,
                    workspaceId = "workspace-1",
                ),
            )

            assertEquals(listOf("qwen-plus", "qwen-max"), models)
            assertEquals(1, compatible.requests.size)
            assertEquals(2, native.requests.size)
            val first = native.requests.first()
            assertTrue(first.query.orEmpty().contains("capabilities=TG"))
            assertTrue(first.query.orEmpty().contains("page_no=1"))
            assertTrue(first.query.orEmpty().contains("page_size=100"))
            assertEquals("Bearer key", first.authorization)
        } finally {
            compatible.close()
            native.close()
        }
    }

    @Test
    fun `DashScope 缺少 WorkspaceId 时返回手动输入错误`() = runTest {
        StubServer { StubResponse(404, "not found") }.use { server ->
            val client = OpenAiCompatibleModelCatalogClient(
                dashScopeNativeEndpoint = DashScopeNativeEndpointResolver { workspaceId, _ ->
                    if (workspaceId.isNullOrBlank()) {
                        null
                    } else {
                        "https://$workspaceId.example.test/api/v1/models"
                    }
                },
            )

            val error = assertFailsWith<ModelCatalogException> {
                client.listModels(
                    ModelCatalogRequest(
                        endpoint = "${server.baseUrl}/compatible-mode/v1",
                        apiKey = "key",
                        providerId = ModelCatalogProviders.DASHSCOPE,
                    ),
                )
            }

            assertEquals(ModelCatalogErrorCode.MANUAL_INPUT_REQUIRED, error.errorCode)
            assertTrue(error.message!!.contains("手动输入"))
        }
    }

    @Test
    fun `DashScope 原生地址按地区选择且校验 WorkspaceId`() {
        assertEquals(
            ModelCatalogProviders.DASHSCOPE_US_NATIVE_ENDPOINT,
            defaultDashScopeNativeEndpoint(null, DashScopeRegion.US),
        )
        assertEquals(
            "https://ws-1.cn-beijing.maas.aliyuncs.com/api/v1/models",
            defaultDashScopeNativeEndpoint("ws-1", DashScopeRegion.CHINA),
        )
        assertNull(defaultDashScopeNativeEndpoint(null, DashScopeRegion.CHINA))
        assertNull(defaultDashScopeNativeEndpoint("bad/host", DashScopeRegion.CHINA))
    }

    @Test
    fun `非法端点映射为 BAD_RESPONSE`() = runTest {
        val client = OpenAiCompatibleModelCatalogClient()

        val error = assertFailsWith<ModelCatalogException> {
            client.listModels(ModelCatalogRequest("ftp://example.test/v1", "key"))
        }

        assertEquals(ModelCatalogErrorCode.BAD_RESPONSE, error.errorCode)
    }

    @Test
    fun `404 映射为 BAD_RESPONSE 并提示接口不存在`() = runTest {
        StubServer { StubResponse(404, "not found") }.use { server ->
            val client = OpenAiCompatibleModelCatalogClient()

            val error = assertFailsWith<ModelCatalogException> {
                client.listModels(ModelCatalogRequest("${server.baseUrl}/v1", "key"))
            }

            assertEquals(ModelCatalogErrorCode.BAD_RESPONSE, error.errorCode)
            assertTrue(error.message!!.contains("不存在"))
        }
    }

    @Test
    fun `504 映射为 TIMEOUT`() = runTest {
        StubServer { StubResponse(504, "") }.use { server ->
            val client = OpenAiCompatibleModelCatalogClient()

            val error = assertFailsWith<ModelCatalogException> {
                client.listModels(ModelCatalogRequest("${server.baseUrl}/v1", "key"))
            }

            assertEquals(ModelCatalogErrorCode.TIMEOUT, error.errorCode)
        }
    }

    @Test
    fun `端点缺少主机名映射为 BAD_RESPONSE`() = runTest {
        val client = OpenAiCompatibleModelCatalogClient()

        val error = assertFailsWith<ModelCatalogException> {
            client.listModels(ModelCatalogRequest("https:///v1", "key"))
        }

        assertEquals(ModelCatalogErrorCode.BAD_RESPONSE, error.errorCode)
    }

    @Test
    fun `模型数量过多被拒绝`() = runTest {
        val ids = (1..(OpenAiCompatibleModelCatalogClient.MAX_MODELS + 1))
            .joinToString(",") { index -> """{"id":"model-$index"}""" }
        StubServer { StubResponse(200, """{"data":[$ids]}""") }.use { server ->
            val client = OpenAiCompatibleModelCatalogClient()

            val error = assertFailsWith<ModelCatalogException> {
                client.listModels(ModelCatalogRequest("${server.baseUrl}/v1", "key"))
            }

            assertEquals(ModelCatalogErrorCode.TOO_LARGE, error.errorCode)
        }
    }

    @Test
    fun `DashScope 兼容接口成功时不回退`() = runTest {
        val native = StubServer {
            StubResponse(200, """{"output":{"models":[{"model":"native-model"}]}}""")
        }
        try {
            StubServer {
                StubResponse(200, """{"data":[{"id":"compatible-model"}]}""")
            }.use { compatible ->
                val client = OpenAiCompatibleModelCatalogClient(
                    dashScopeNativeEndpoint = DashScopeNativeEndpointResolver { _, _ ->
                        "${native.baseUrl}/api/v1/models"
                    },
                )

                val models = client.listModels(
                    ModelCatalogRequest(
                        endpoint = "${compatible.baseUrl}/compatible-mode/v1",
                        apiKey = "key",
                        providerId = ModelCatalogProviders.DASHSCOPE,
                    ),
                )

                assertEquals(listOf("compatible-model"), models)
                assertTrue(native.requests.isEmpty())
            }
        } finally {
            native.close()
        }
    }

    @Test
    fun `DashScope 兼容接口认证失败时不回退`() = runTest {
        val native = StubServer {
            StubResponse(200, """{"output":{"models":[{"model":"native-model"}]}}""")
        }
        try {
            StubServer { StubResponse(401, "unauthorized") }.use { compatible ->
                val client = OpenAiCompatibleModelCatalogClient(
                    dashScopeNativeEndpoint = DashScopeNativeEndpointResolver { _, _ ->
                        "${native.baseUrl}/api/v1/models"
                    },
                )

                val error = assertFailsWith<ModelCatalogException> {
                    client.listModels(
                        ModelCatalogRequest(
                            endpoint = "${compatible.baseUrl}/compatible-mode/v1",
                            apiKey = "key",
                            providerId = ModelCatalogProviders.DASHSCOPE,
                            workspaceId = "workspace-1",
                        ),
                    )
                }

                assertEquals(ModelCatalogErrorCode.UNAUTHORIZED, error.errorCode)
                assertTrue(native.requests.isEmpty())
            }
        } finally {
            native.close()
        }
    }

    @Test
    fun `DashScope 原生认证失败时保留错误分类`() = runTest {
        val native = StubServer { StubResponse(401, "unauthorized") }
        try {
            StubServer { StubResponse(404, "not found") }.use { compatible ->
                val client = OpenAiCompatibleModelCatalogClient(
                    dashScopeNativeEndpoint = DashScopeNativeEndpointResolver { _, _ ->
                        "${native.baseUrl}/api/v1/models"
                    },
                )

                val error = assertFailsWith<ModelCatalogException> {
                    client.listModels(
                        ModelCatalogRequest(
                            endpoint = "${compatible.baseUrl}/compatible-mode/v1",
                            apiKey = "key",
                            providerId = ModelCatalogProviders.DASHSCOPE,
                            workspaceId = "workspace-1",
                        ),
                    )
                }

                assertEquals(ModelCatalogErrorCode.UNAUTHORIZED, error.errorCode)
            }
        } finally {
            native.close()
        }
    }

    @Test
    fun `DashScope 原生接口异常时返回手动输入错误`() = runTest {
        val native = StubServer { StubResponse(500, "boom") }
        try {
            StubServer { StubResponse(404, "not found") }.use { compatible ->
                val client = OpenAiCompatibleModelCatalogClient(
                    dashScopeNativeEndpoint = DashScopeNativeEndpointResolver { _, _ ->
                        "${native.baseUrl}/api/v1/models"
                    },
                )

                val error = assertFailsWith<ModelCatalogException> {
                    client.listModels(
                        ModelCatalogRequest(
                            endpoint = "${compatible.baseUrl}/compatible-mode/v1",
                            apiKey = "key",
                            providerId = ModelCatalogProviders.DASHSCOPE,
                            workspaceId = "workspace-1",
                        ),
                    )
                }

                assertEquals(ModelCatalogErrorCode.MANUAL_INPUT_REQUIRED, error.errorCode)
            }
        } finally {
            native.close()
        }
    }

    @Test
    fun `DashScope 原生响应缺少 output 时返回手动输入错误`() = runTest {
        val native = StubServer { StubResponse(200, """{"request_id":"x"}""") }
        try {
            StubServer { StubResponse(404, "not found") }.use { compatible ->
                val client = OpenAiCompatibleModelCatalogClient(
                    dashScopeNativeEndpoint = DashScopeNativeEndpointResolver { _, _ ->
                        "${native.baseUrl}/api/v1/models"
                    },
                )

                val error = assertFailsWith<ModelCatalogException> {
                    client.listModels(
                        ModelCatalogRequest(
                            endpoint = "${compatible.baseUrl}/compatible-mode/v1",
                            apiKey = "key",
                            providerId = ModelCatalogProviders.DASHSCOPE,
                            workspaceId = "workspace-1",
                        ),
                    )
                }

                assertEquals(ModelCatalogErrorCode.MANUAL_INPUT_REQUIRED, error.errorCode)
            }
        } finally {
            native.close()
        }
    }

    @Test
    fun `DashScope 原生响应缺少 models 时返回手动输入错误`() = runTest {
        val native = StubServer { StubResponse(200, """{"output":{"total":1}}""") }
        try {
            StubServer { StubResponse(404, "not found") }.use { compatible ->
                val client = OpenAiCompatibleModelCatalogClient(
                    dashScopeNativeEndpoint = DashScopeNativeEndpointResolver { _, _ ->
                        "${native.baseUrl}/api/v1/models"
                    },
                )

                val error = assertFailsWith<ModelCatalogException> {
                    client.listModels(
                        ModelCatalogRequest(
                            endpoint = "${compatible.baseUrl}/compatible-mode/v1",
                            apiKey = "key",
                            providerId = ModelCatalogProviders.DASHSCOPE,
                            workspaceId = "workspace-1",
                        ),
                    )
                }

                assertEquals(ModelCatalogErrorCode.MANUAL_INPUT_REQUIRED, error.errorCode)
            }
        } finally {
            native.close()
        }
    }

    @Test
    fun `DashScope 原生接口无 total 时按短页结束`() = runTest {
        val native = StubServer { request ->
            val page = request.query.orEmpty()
                .substringAfter("page_no=", "1")
                .substringBefore('&')
            if (page == "1") {
                StubResponse(200, """{"output":{"models":[{"model":"single-model"}]}}""")
            } else {
                StubResponse(200, """{"output":{"models":[]}}""")
            }
        }
        try {
            StubServer { StubResponse(404, "not found") }.use { compatible ->
                val client = OpenAiCompatibleModelCatalogClient(
                    dashScopeNativeEndpoint = DashScopeNativeEndpointResolver { _, _ ->
                        "${native.baseUrl}/api/v1/models"
                    },
                )

                val models = client.listModels(
                    ModelCatalogRequest(
                        endpoint = "${compatible.baseUrl}/compatible-mode/v1",
                        apiKey = "key",
                        providerId = ModelCatalogProviders.DASHSCOPE,
                        workspaceId = "workspace-1",
                    ),
                )

                assertEquals(listOf("single-model"), models)
                assertEquals(1, native.requests.size)
            }
        } finally {
            native.close()
        }
    }

    @Test
    fun `DashScope 原生返回空列表时提示手动输入`() = runTest {
        val native = StubServer { StubResponse(200, """{"output":{"total":0,"models":[]}}""") }
        try {
            StubServer { StubResponse(404, "not found") }.use { compatible ->
                val client = OpenAiCompatibleModelCatalogClient(
                    dashScopeNativeEndpoint = DashScopeNativeEndpointResolver { _, _ ->
                        "${native.baseUrl}/api/v1/models"
                    },
                )

                val error = assertFailsWith<ModelCatalogException> {
                    client.listModels(
                        ModelCatalogRequest(
                            endpoint = "${compatible.baseUrl}/compatible-mode/v1",
                            apiKey = "key",
                            providerId = ModelCatalogProviders.DASHSCOPE,
                            workspaceId = "workspace-1",
                        ),
                    )
                }

                assertEquals(ModelCatalogErrorCode.MANUAL_INPUT_REQUIRED, error.errorCode)
            }
        } finally {
            native.close()
        }
    }

    @Test
    fun `日志不包含 API Key`() = runTest {
        val logger = Logger.getLogger(OpenAiCompatibleModelCatalogClient::class.java.name)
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
            StubServer { StubResponse(200, """{"data":[{"id":"model"}]}""") }.use { server ->
                val client = OpenAiCompatibleModelCatalogClient()
                client.listModels(
                    ModelCatalogRequest("${server.baseUrl}/v1", "super-secret-key"),
                )
            }
        } finally {
            logger.removeHandler(handler)
            logger.level = previousLevel
        }

        assertTrue(records.isNotEmpty())
        assertFalse(records.any { it.contains("super-secret-key") })
    }

    private class StubServer(
        private val respond: (CapturedRequest) -> StubResponse,
    ) : AutoCloseable {
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = CopyOnWriteArrayList<CapturedRequest>()
        val baseUrl: String
            get() = "http://127.0.0.1:${server.address.port}"

        init {
            server.createContext("/") { exchange ->
                val request = CapturedRequest(
                    method = exchange.requestMethod,
                    path = exchange.requestURI.path,
                    query = exchange.requestURI.rawQuery,
                    authorization = exchange.requestHeaders.getFirst("Authorization"),
                )
                requests += request
                val response = respond(request)
                if (response.delayMs > 0) {
                    Thread.sleep(response.delayMs)
                }
                runCatching { writeResponse(exchange, response) }
            }
            server.start()
        }

        private fun writeResponse(exchange: HttpExchange, response: StubResponse) {
            val bytes = response.body.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            response.location?.let { exchange.responseHeaders.add("Location", it) }
            exchange.sendResponseHeaders(response.status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        override fun close() {
            server.stop(0)
        }
    }

    private data class CapturedRequest(
        val method: String,
        val path: String,
        val query: String?,
        val authorization: String?,
    )

    private data class StubResponse(
        val status: Int,
        val body: String,
        val delayMs: Long = 0L,
        val location: String? = null,
    )
}
