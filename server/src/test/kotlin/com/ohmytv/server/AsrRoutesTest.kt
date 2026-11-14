package com.ohmytv.server

import com.ohmytv.core.asr.AsrConfig
import com.ohmytv.core.asr.AsrErrorCode
import com.ohmytv.core.asr.AsrException
import com.ohmytv.core.asr.AsrRequest
import com.ohmytv.core.asr.AsrResult
import com.ohmytv.core.asr.AsrSettingsRepository
import com.ohmytv.core.asr.AsrSnapshot
import com.ohmytv.core.asr.AsrStore
import com.ohmytv.core.asr.DefaultAsrSettingsRepository
import com.ohmytv.core.settings.ProfileCipher
import com.ohmytv.testkit.FakeAsrClient
import com.ohmytv.server.routes.AsrWriteRequest
import io.ktor.client.HttpClient
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.contentType
import io.ktor.http.headers
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.utils.io.core.ByteReadPacket
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 语音识别配置接口的集成测试：覆盖鉴权、限流、脱敏、校验与故障。 */
class AsrRoutesTest {

    private val secretId = "id-1234567890"
    private val secretKey = "key-abcdefghijklmnop"

    @Test
    fun `写入请求的 toString 不包含明文密钥`() {
        val request = AsrWriteRequest(secretId = secretId, secretKey = secretKey)

        val text = request.toString()

        assertFalse(text.contains(secretId))
        assertFalse(text.contains(secretKey))
        assertTrue(text.contains("****"))
    }

    @Test
    fun `未认证访问 ASR 接口返回 401`() = testApplication {
        startAgent(asrSettingsRepository = newRepository())

        val responses = listOf(
            pairingClient().get("/api/asr"),
            pairingClient().put("/api/asr") {
                jsonBody("""{"secretId":"a","secretKey":"b"}""")
            },
        )

        responses.forEach { response ->
            assertEquals(HttpStatusCode.Unauthorized, response.status)
        }
    }

    @Test
    fun `非局域网 Origin 访问 ASR 接口返回 403`() = testApplication {
        val controller = startAgent(asrSettingsRepository = newRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        val get = client.get("/api/asr") {
            header(HttpHeaders.Origin, "http://evil.test:8080")
        }
        val put = client.put("/api/asr") {
            header(HttpHeaders.Origin, "http://evil.test:8080")
            jsonBody("""{"secretId":"a","secretKey":"b"}""")
        }

        assertEquals(HttpStatusCode.Forbidden, get.status)
        assertEquals(HttpStatusCode.Forbidden, put.status)
        assertTrue(get.bodyAsText().contains("来源站点"))
    }

    @Test
    fun `ASR 接口超过限流返回 429`() = testApplication {
        val controller = startAgent(asrSettingsRepository = newRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        repeat(30) {
            assertEquals(HttpStatusCode.OK, client.get("/api/asr").status)
        }
        val limited = client.get("/api/asr")

        assertEquals(HttpStatusCode.TooManyRequests, limited.status)
        assertTrue(limited.bodyAsText().contains("频繁"))
    }

    @Test
    fun `GET 默认返回未配置的腾讯云状态`() = testApplication {
        val controller = startAgent(asrSettingsRepository = newRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).get("/api/asr")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
        assertEquals("nosniff", response.headers["X-Content-Type-Options"])
        val json = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        assertEquals("tencent", json["provider"]!!.jsonPrimitive.content)
        assertEquals("false", json["hasSecretId"]!!.jsonPrimitive.content)
        assertEquals("false", json["hasSecretKey"]!!.jsonPrimitive.content)
    }

    @Test
    fun `PUT 保存后 GET 返回脱敏状态且不含明文`() = testApplication {
        val repository = newRepository()
        val controller = startAgent(asrSettingsRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        val put = client.put("/api/asr") {
            jsonBody("""{"provider":"tencent","secretId":"$secretId","secretKey":"$secretKey"}""")
        }

        assertEquals(HttpStatusCode.OK, put.status)
        assertFalse(put.bodyAsText().contains(secretId))
        assertFalse(put.bodyAsText().contains(secretKey))

        val stored = repository.loadAsrConfig()
        assertEquals(secretId, stored?.secretId)
        assertEquals(secretKey, stored?.secretKey)

        val get = client.get("/api/asr")
        val body = get.bodyAsText()
        assertFalse(body.contains(secretId))
        assertFalse(body.contains(secretKey))
        val json = Json.parseToJsonElement(body).jsonObject
        assertEquals("tencent", json["provider"]!!.jsonPrimitive.content)
        assertEquals("true", json["hasSecretId"]!!.jsonPrimitive.content)
        assertEquals("true", json["hasSecretKey"]!!.jsonPrimitive.content)
    }

    @Test
    fun `留空 provider 保存为 tencent`() = testApplication {
        val repository = newRepository()
        val controller = startAgent(asrSettingsRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)

        authorizedClient(cookie).put("/api/asr") {
            jsonBody("""{"secretId":"a","secretKey":"b"}""")
        }

        assertEquals("tencent", repository.loadAsrConfig()?.provider)
    }

    @Test
    fun `PUT 非 JSON 返回 415，非法 JSON 与过大请求体返回 400`() = testApplication {
        val controller = startAgent(asrSettingsRepository = newRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        val notJson = client.put("/api/asr") {
            contentType(ContentType.Text.Plain)
            setBody("""{"secretId":"a"}""")
        }
        val invalid = client.put("/api/asr") { jsonBody("{not-json") }
        val tooLarge = client.put("/api/asr") { jsonBody("x".repeat(20_000)) }

        assertEquals(HttpStatusCode.UnsupportedMediaType, notJson.status)
        assertEquals(HttpStatusCode.BadRequest, invalid.status)
        assertEquals(HttpStatusCode.BadRequest, tooLarge.status)
        assertTrue(notJson.bodyAsText().contains("application/json"))
        assertTrue(invalid.bodyAsText().contains("JSON"))
        assertTrue(tooLarge.bodyAsText().contains("过大"))
    }

    @Test
    fun `ASR 仓库未初始化时返回 503`() = testApplication {
        val controller = startAgent()
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        assertEquals(HttpStatusCode.ServiceUnavailable, client.get("/api/asr").status)
        assertEquals(
            HttpStatusCode.ServiceUnavailable,
            client.put("/api/asr") { jsonBody("{}") }.status,
        )
    }

    @Test
    fun `ASR 读取失败返回明确的 500`() = testApplication {
        val repository = FaultyAsrRepository(newRepository()).apply { failLoad = true }
        val controller = startAgent(asrSettingsRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).get("/api/asr")

        assertEquals(HttpStatusCode.InternalServerError, response.status)
        assertTrue(response.bodyAsText().contains("读取失败"))
    }

    @Test
    fun `ASR 保存失败返回明确的 500`() = testApplication {
        val repository = FaultyAsrRepository(newRepository()).apply { failSave = true }
        val controller = startAgent(asrSettingsRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).put("/api/asr") {
            jsonBody("""{"secretId":"a","secretKey":"b"}""")
        }

        assertEquals(HttpStatusCode.InternalServerError, response.status)
        assertTrue(response.bodyAsText().contains("保存失败"))
    }

    @Test
    fun `POST 音频返回识别文字并记录请求`() = testApplication {
        val asr = FakeAsrClient().apply { enqueue(AsrResult("搜索庆余年")) }
        val controller = startAgent(asrClient = asr)
        val cookie = pairingClient().pairAndGetCookie(controller)
        val audio = ByteArray(3_200) { (it % 256).toByte() }

        val response = authorizedClient(cookie).post("/api/asr") {
            setBody(asrBody(audio))
        }

        assertEquals(HttpStatusCode.OK, response.status)
        val json = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        assertEquals("搜索庆余年", json["text"]!!.jsonPrimitive.content)
        assertEquals(listOf(AsrRequest(audio)), asr.requests)
    }

    @Test
    fun `未认证提交音频返回 401`() = testApplication {
        startAgent(asrClient = FakeAsrClient())

        val response = pairingClient().post("/api/asr") {
            setBody(asrBody(ByteArray(1_600)))
        }

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `未注入 AsrClient 返回 503 未配置`() = testApplication {
        val controller = startAgent()
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/asr") {
            setBody(asrBody(ByteArray(1_600)))
        }

        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        val json = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        assertEquals("ASR_NOT_CONFIGURED", json["code"]!!.jsonPrimitive.content)
        assertTrue(response.bodyAsText().contains("未配置"))
    }

    @Test
    fun `音频超过 30 秒返回 413`() = testApplication {
        val controller = startAgent(asrClient = FakeAsrClient())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/asr") {
            setBody(asrBody(ByteArray(960_001)))
        }

        assertEquals(HttpStatusCode.PayloadTooLarge, response.status)
        assertTrue(response.bodyAsText().contains("30 秒"))
    }

    @Test
    fun `请求体超过 Content-Length 上限返回 413`() = testApplication {
        val controller = startAgent(asrClient = FakeAsrClient())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/asr") {
            setBody(asrBody(ByteArray(1_300_000)))
        }

        assertEquals(HttpStatusCode.PayloadTooLarge, response.status)
        assertTrue(response.bodyAsText().contains("请求体过大"))
    }

    @Test
    fun `缺少音频分片返回 400`() = testApplication {
        val controller = startAgent(asrClient = FakeAsrClient())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/asr") {
            setBody(MultiPartFormDataContent(formData { append("note", "hello") }))
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(response.bodyAsText().contains("缺少音频"))
    }

    @Test
    fun `非 multipart 请求返回 415`() = testApplication {
        val controller = startAgent(asrClient = FakeAsrClient())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/asr") {
            contentType(ContentType.Application.Json)
            setBody("{}")
        }

        assertEquals(HttpStatusCode.UnsupportedMediaType, response.status)
    }

    @Test
    fun `AsrClient 未配置密钥返回 503 且不泄露密钥`() = testApplication {
        val asr = FakeAsrClient().apply {
            failWith(AsrErrorCode.NOT_CONFIGURED, "未配置语音识别，请在网页端填写腾讯云密钥")
        }
        val controller = startAgent(asrClient = asr)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/asr") {
            setBody(asrBody(ByteArray(1_600)))
        }

        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        val body = response.bodyAsText()
        assertFalse(body.contains(secretId))
        assertFalse(body.contains(secretKey))
        val json = Json.parseToJsonElement(body).jsonObject
        assertEquals("ASR_NOT_CONFIGURED", json["code"]!!.jsonPrimitive.content)
    }

    @Test
    fun `AsrClient 超时返回 504`() = testApplication {
        val asr = FakeAsrClient().apply { failWith(AsrErrorCode.TIMEOUT) }
        val controller = startAgent(asrClient = asr)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/asr") {
            setBody(asrBody(ByteArray(1_600)))
        }

        assertEquals(HttpStatusCode.GatewayTimeout, response.status)
    }

    @Test
    fun `AsrClient 限流返回 429`() = testApplication {
        val asr = FakeAsrClient().apply { failWith(AsrErrorCode.RATE_LIMITED) }
        val controller = startAgent(asrClient = asr)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/asr") {
            setBody(asrBody(ByteArray(1_600)))
        }

        assertEquals(HttpStatusCode.TooManyRequests, response.status)
    }

    private fun newRepository(): DefaultAsrSettingsRepository =
        DefaultAsrSettingsRepository(InMemoryAsrStore(), ReversingProfileCipher())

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

    private fun asrBody(audio: ByteArray): MultiPartFormDataContent = MultiPartFormDataContent(
        listOf(
            PartData.FileItem(
                provider = { ByteReadPacket(audio) },
                dispose = {},
                partHeaders = headers {
                    append(
                        HttpHeaders.ContentDisposition,
                        "form-data; name=\"audio\"; filename=\"audio.pcm\"",
                    )
                    append(HttpHeaders.ContentType, "application/octet-stream")
                },
            ),
        ),
    )

    private class InMemoryAsrStore : AsrStore {
        private var snapshot: AsrSnapshot = AsrSnapshot()

        override fun load(): AsrSnapshot = snapshot

        override fun save(snapshot: AsrSnapshot) {
            this.snapshot = snapshot
        }

        override fun clear() {
            snapshot = AsrSnapshot()
        }
    }

    private class ReversingProfileCipher : ProfileCipher {
        override fun encrypt(plain: String): String = "enc:" + plain.reversed()

        override fun decrypt(encoded: String): String = encoded.removePrefix("enc:").reversed()

        override fun reset() = Unit
    }

    /** 可按操作注入失败的 ASR 仓库。 */
    private class FaultyAsrRepository(
        private val delegate: AsrSettingsRepository,
    ) : AsrSettingsRepository {
        var failLoad: Boolean = false
        var failSave: Boolean = false

        override fun loadAsrConfig(): AsrConfig? =
            if (failLoad) error("boom") else delegate.loadAsrConfig()

        override fun saveAsrConfig(config: AsrConfig) {
            if (failSave) error("boom") else delegate.saveAsrConfig(config)
        }

        override fun clearAsrConfig() = delegate.clearAsrConfig()
    }
}