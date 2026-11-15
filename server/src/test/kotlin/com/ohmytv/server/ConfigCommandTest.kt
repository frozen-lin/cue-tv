package com.ohmytv.server

import com.ohmytv.core.settings.LlmConfigTester
import com.ohmytv.core.settings.LlmProfileValidationException
import com.ohmytv.core.settings.LlmSettings
import com.ohmytv.core.settings.LlmTestErrorCode
import com.ohmytv.core.settings.LlmTestResult
import com.ohmytv.core.settings.SettingsRepository
import com.ohmytv.core.status.AccessibilityEnableResult
import com.ohmytv.core.status.AccessibilityEnabler
import com.ohmytv.core.status.RuntimeStatus
import com.ohmytv.testkit.FakeDeviceGateway
import com.ohmytv.testkit.FakeLlm
import com.ohmytv.testkit.FakeRuntimeStatusProvider
import com.ohmytv.testkit.InMemorySettingsRepository
import io.ktor.client.HttpClient
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ConfigCommandTest {

    @Test
    fun `未认证访问配置和状态接口返回 401`() = testApplication {
        startAgent(settingsRepository = InMemorySettingsRepository())

        assertEquals(HttpStatusCode.Unauthorized, pairingClient().get("/api/config").status)
        assertEquals(HttpStatusCode.Unauthorized, pairingClient().get("/api/status").status)
        assertEquals(
            HttpStatusCode.Unauthorized,
            pairingClient().put("/api/config") { jsonBody(UPDATE_BODY) }.status,
        )
        assertEquals(
            HttpStatusCode.Unauthorized,
            pairingClient().post("/api/config/test") { jsonBody(UPDATE_BODY) }.status,
        )
    }

    @Test
    fun `伪造会话 Cookie 返回 401`() = testApplication {
        startAgent(settingsRepository = InMemorySettingsRepository())

        val response = pairingClient().get("/api/config") {
            header(HttpHeaders.Cookie, "tv_session=forged")
        }

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `GET 配置返回掩码且绝不返回明文 Key`() = testApplication {
        val repository = InMemorySettingsRepository(
            LlmSettings("https://api.example.test/v1", "sk-super-secret-1234", "qwen-plus"),
        )
        val controller = startAgent(
            settingsRepository = repository,
            llmClient = FakeLlm(),
            deviceGateway = FakeDeviceGateway(),
        )
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).get("/api/config")

        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertFalse(body.contains("sk-super-secret-1234"))
        assertTrue(body.contains("sk-****1234"))
        val json = Json.parseToJsonElement(body).jsonObject
        assertEquals("https://api.example.test/v1", json["baseUrl"]?.jsonPrimitive?.content)
        assertEquals("qwen-plus", json["model"]?.jsonPrimitive?.content)
        assertEquals("true", json["configured"]?.jsonPrimitive?.content)
        assertEquals("true", json["agentAvailable"]?.jsonPrimitive?.content)
    }

    @Test
    fun `PUT 保存配置并触发运行时 LLM 更新`() = testApplication {
        val repository = InMemorySettingsRepository()
        val controller = startAgent(settingsRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)
        assertEquals(null, controller.llmClient)

        val response = authorizedClient(cookie).put("/api/config") { jsonBody(UPDATE_BODY) }

        assertEquals(HttpStatusCode.OK, response.status)
        val saved = assertNotNull(repository.loadLlmSettings())
        assertEquals("https://api.example.test/v1", saved.baseUrl)
        assertEquals("sk-abcdefgh1234", saved.apiKey)
        assertEquals("qwen-plus", saved.model)
        assertNotNull(controller.llmClient)
        val body = response.bodyAsText()
        assertFalse(body.contains("sk-abcdefgh1234"))
        assertTrue(body.contains("sk-****1234"))
    }

    @Test
    fun `PUT 校验 URL 和模型并返回 400`() = testApplication {
        val repository = InMemorySettingsRepository()
        val controller = startAgent(settingsRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        val badUrl = client.put("/api/config") {
            jsonBody("""{"baseUrl":"ftp://api.example.test","apiKey":"sk-12345678","model":"m"}""")
        }
        val blankModel = client.put("/api/config") {
            jsonBody("""{"baseUrl":"https://api.example.test/v1","apiKey":"sk-12345678","model":" "}""")
        }
        val missingKey = client.put("/api/config") {
            jsonBody("""{"baseUrl":"https://api.example.test/v1","apiKey":"","model":"m"}""")
        }

        assertEquals(HttpStatusCode.BadRequest, badUrl.status)
        assertEquals(HttpStatusCode.BadRequest, blankModel.status)
        assertEquals(HttpStatusCode.BadRequest, missingKey.status)
        assertTrue(badUrl.bodyAsText().contains("http"))
        assertTrue(blankModel.bodyAsText().contains("模型"))
        assertTrue(missingKey.bodyAsText().contains("API Key"))
        assertEquals(null, repository.loadLlmSettings())
    }

    @Test
    fun `PUT 未填写 API Key 时同一主机保留已有 Key`() = testApplication {
        val repository = InMemorySettingsRepository(
            LlmSettings("https://old.example.test/v1", "sk-existing-key-9999", "old-model"),
        )
        val controller = startAgent(settingsRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).put("/api/config") {
            jsonBody(
                """{"baseUrl":"https://old.example.test/v2","apiKey":"","model":"new-model"}""",
            )
        }

        assertEquals(HttpStatusCode.OK, response.status)
        val saved = assertNotNull(repository.loadLlmSettings())
        assertEquals("https://old.example.test/v2", saved.baseUrl)
        assertEquals("sk-existing-key-9999", saved.apiKey)
        assertEquals("new-model", saved.model)
    }

    @Test
    fun `更换主机且未填写 API Key 时返回 400 并保留旧配置`() = testApplication {
        val oldSettings = LlmSettings(
            "https://old.example.test/v1",
            "sk-existing-key-9999",
            "old-model",
        )
        val repository = InMemorySettingsRepository(oldSettings)
        val controller = startAgent(settingsRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).put("/api/config") {
            jsonBody(
                """{"baseUrl":"https://evil.example.test/v1","apiKey":"","model":"new-model"}""",
            )
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(response.bodyAsText().contains("重新填写 API Key"))
        assertEquals(oldSettings, repository.loadLlmSettings())
    }

    @Test
    fun `更换端口且未填写 API Key 时返回 400`() = testApplication {
        val repository = InMemorySettingsRepository(
            LlmSettings("https://old.example.test:8443/v1", "sk-existing-key-9999", "old-model"),
        )
        val controller = startAgent(settingsRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).put("/api/config") {
            jsonBody(
                """{"baseUrl":"https://old.example.test:9443/v1","apiKey":"","model":"new-model"}""",
            )
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun `配置测试更换主机且未填写 API Key 时不会外带已保存 Key`() = testApplication {
        val tester = FakeTester()
        val repository = InMemorySettingsRepository(
            LlmSettings("https://old.example.test/v1", "sk-existing-key-9999", "old-model"),
        )
        val controller = startAgent(
            settingsRepository = repository,
            llmConfigTester = tester,
        )
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/config/test") {
            jsonBody(
                """{"baseUrl":"https://evil.example.test/v1","apiKey":"","model":"old-model"}""",
            )
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(null, tester.tested)
    }

    @Test
    fun `非 JSON 内容类型返回 415`() = testApplication {
        val controller = startAgent(settingsRepository = InMemorySettingsRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).put("/api/config") {
            contentType(ContentType.Text.Plain)
            setBody(UPDATE_BODY)
        }

        assertEquals(HttpStatusCode.UnsupportedMediaType, response.status)
    }

    @Test
    fun `非局域网 Origin 返回 403`() = testApplication {
        val controller = startAgent(settingsRepository = InMemorySettingsRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).get("/api/config") {
            header(HttpHeaders.Origin, "http://evil.test:8080")
        }

        assertEquals(HttpStatusCode.Forbidden, response.status)
    }

    @Test
    fun `POST 配置测试返回成功和明确错误码`() = testApplication {
        val repository = InMemorySettingsRepository()
        val tester = FakeTester()
        val controller = startAgent(settingsRepository = repository, llmConfigTester = tester)
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        val success = client.post("/api/config/test") { jsonBody(UPDATE_BODY) }
        assertEquals(HttpStatusCode.OK, success.status)
        assertTrue(success.bodyAsText().contains("\"success\":true"))
        assertNotNull(tester.tested)

        tester.result = LlmTestResult.failure(
            LlmTestErrorCode.TOOL_CALL_UNSUPPORTED,
            "模型不支持工具调用",
        )
        val failure = client.post("/api/config/test") { jsonBody(UPDATE_BODY) }
        val body = failure.bodyAsText()
        assertTrue(body.contains("\"success\":false"))
        assertTrue(body.contains("TOOL_CALL_UNSUPPORTED"))
        assertTrue(body.contains("模型不支持工具调用"))
        assertFalse(body.contains("sk-abcdefgh1234"))
    }

    @Test
    fun `GET 状态汇总运行时自检与当前任务`() = testApplication {
        val provider = FakeRuntimeStatusProvider(
            RuntimeStatus(
                shizukuState = "not_running",
                accessibilityEnabled = true,
                keepAliveMode = "pip",
                targetAppDetected = true,
                targetAppPackageName = "com.huawei.himovceie",
                targetAppVersion = "5.0.46",
                tvIp = "192.168.1.5",
                llmConfigured = true,
                llmMaskedApiKey = "sk-****1234",
                agentAvailable = true,
                serverRunning = true,
            ),
        )
        val controller = startAgent(
            settingsRepository = InMemorySettingsRepository(
                LlmSettings("https://api.example.test/v1", "sk-super-secret-1234", "qwen-plus"),
            ),
            statusProvider = provider,
            llmClient = FakeLlm(),
        )
        controller.updateTaskStatus("running", "第 3 步：observe")
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).get("/api/status")

        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains("not_running"))
        assertTrue(body.contains("keepAliveMode"))
        assertTrue(body.contains("pip"))
        assertTrue(body.contains("com.huawei.himovceie"))
        assertTrue(body.contains("5.0.46"))
        assertTrue(body.contains("192.168.1.5"))
        assertTrue(body.contains("running"))
        assertTrue(body.contains("第 3 步"))
        assertTrue(body.contains("sk-****1234"))
        assertFalse(body.contains("sk-super-secret-1234"))
    }

    @Test
    fun `POST 启用无障碍成功返回方法`() = testApplication {
        val enabler = FakeAccessibilityEnabler(AccessibilityEnableResult.Success("direct"))
        val controller = startAgent(accessibilityEnabler = enabler)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/accessibility/enable")

        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains("\"success\":true"))
        assertTrue(body.contains("\"method\":\"direct\""))
        assertEquals(1, enabler.calls)
    }

    @Test
    fun `POST 启用无障碍失败返回可读提示`() = testApplication {
        val enabler = FakeAccessibilityEnabler(
            AccessibilityEnableResult.Failure("请执行 adb shell pm grant ..."),
        )
        val controller = startAgent(accessibilityEnabler = enabler)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/accessibility/enable")

        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains("\"success\":false"))
        assertTrue(body.contains("pm grant"))
    }

    @Test
    fun `未认证启用无障碍返回 401`() = testApplication {
        startAgent(accessibilityEnabler = FakeAccessibilityEnabler())

        assertEquals(
            HttpStatusCode.Unauthorized,
            pairingClient().post("/api/accessibility/enable").status,
        )
    }

    @Test
    fun `未注入启用能力返回 503`() = testApplication {
        val controller = startAgent()
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/accessibility/enable")

        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
    }

    @Test
    fun `非法 JSON 和过大请求体返回 400`() = testApplication {
        val controller = startAgent(settingsRepository = InMemorySettingsRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        val invalid = client.put("/api/config") { jsonBody("{not-json") }
        val tooLarge = client.put("/api/config") { jsonBody("x".repeat(9_000)) }

        assertEquals(HttpStatusCode.BadRequest, invalid.status)
        assertEquals(HttpStatusCode.BadRequest, tooLarge.status)
        assertTrue(invalid.bodyAsText().contains("JSON"))
        assertTrue(tooLarge.bodyAsText().contains("过大"))
    }

    @Test
    fun `配置存储未初始化时返回 503`() = testApplication {
        val controller = startAgent()
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        assertEquals(HttpStatusCode.ServiceUnavailable, client.get("/api/config").status)
        assertEquals(
            HttpStatusCode.ServiceUnavailable,
            client.put("/api/config") { jsonBody(UPDATE_BODY) }.status,
        )
        assertEquals(
            HttpStatusCode.ServiceUnavailable,
            client.post("/api/config/test") { jsonBody(UPDATE_BODY) }.status,
        )
    }

    @Test
    fun `配置接口超过限流返回 429`() = testApplication {
        val controller = startAgent(settingsRepository = InMemorySettingsRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        repeat(30) {
            assertEquals(HttpStatusCode.OK, client.get("/api/config").status)
        }
        val limited = client.get("/api/config")

        assertEquals(HttpStatusCode.TooManyRequests, limited.status)
        assertTrue(limited.bodyAsText().contains("频繁"))
    }

    @Test
    fun `保存失败返回 500 且不泄露异常详情`() = testApplication {
        val controller = startAgent(settingsRepository = FailingSettingsRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).put("/api/config") { jsonBody(UPDATE_BODY) }

        assertEquals(HttpStatusCode.InternalServerError, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains("配置保存失败"))
        assertFalse(body.contains("boom"))
    }

    @Test
    fun `档案校验失败返回 400 和可读消息`() = testApplication {
        val controller = startAgent(settingsRepository = ValidationFailingSettingsRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).put("/api/config") { jsonBody(UPDATE_BODY) }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(response.bodyAsText().contains("档案名称不能为空"))
    }

    @Test
    fun `网页包含配置档案列表与编辑表单`() = testApplication {
        startAgent(settingsRepository = InMemorySettingsRepository())

        val page = pairingClient().get("/")

        assertEquals(HttpStatusCode.OK, page.status)
        val body = webBundle()
        assertTrue(body.contains("模型配置"))
        assertTrue(body.contains("新增档案"))
        assertTrue(body.contains("端点 base_url"))
        assertTrue(body.contains("API Key"))
        assertTrue(body.contains("测试连接"))
        assertTrue(body.contains("保存并启用"))
    }

    private fun ApplicationTestBuilder.authorizedClient(cookie: String): HttpClient =
        createClient {
            followRedirects = false
            defaultRequest {
                header(HttpHeaders.Cookie, "tv_session=$cookie")
            }
        }

    private fun io.ktor.client.request.HttpRequestBuilder.jsonBody(body: String) {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private class FakeTester(
        var result: LlmTestResult = LlmTestResult.success(),
    ) : LlmConfigTester {
        var tested: LlmSettings? = null

        override suspend fun test(settings: LlmSettings): LlmTestResult {
            tested = settings
            return result
        }
    }

    private class FailingSettingsRepository : SettingsRepository {
        override fun loadLlmSettings(): LlmSettings? = null

        override fun saveLlmSettings(settings: LlmSettings) {
            throw IllegalStateException("boom")
        }

        override fun clearLlmSettings() = Unit
    }

    private class ValidationFailingSettingsRepository : SettingsRepository {
        override fun loadLlmSettings(): LlmSettings? = null

        override fun saveLlmSettings(settings: LlmSettings) {
            throw LlmProfileValidationException("档案名称不能为空")
        }

        override fun clearLlmSettings() = Unit
    }

    private class FakeAccessibilityEnabler(
        private val result: AccessibilityEnableResult = AccessibilityEnableResult.Success("direct"),
    ) : AccessibilityEnabler {
        var calls = 0
            private set

        override suspend fun enable(): AccessibilityEnableResult {
            calls += 1
            return result
        }
    }

    private companion object {
        const val UPDATE_BODY =
            """{"baseUrl":"https://api.example.test/v1","apiKey":"sk-abcdefgh1234","model":"qwen-plus"}"""
    }
}
