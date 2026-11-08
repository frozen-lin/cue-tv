package com.ohmytv.server
import com.ohmytv.server.routes.ProfileWriteRequest

import com.ohmytv.core.settings.DefaultProfileRepository
import com.ohmytv.core.settings.LlmProfile
import com.ohmytv.core.settings.ProfileCipher
import com.ohmytv.core.settings.ProfileRepository
import com.ohmytv.core.settings.ProfileSnapshot
import com.ohmytv.core.settings.ProfileStore
import io.ktor.client.HttpClient
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.utils.io.ByteReadChannel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 档案接口的集成测试：覆盖 CRUD、激活、删除、鉴权、限流与非法请求。 */
class ProfileRoutesTest {

    @Test
    fun `写入请求的 toString 不包含明文 Key`() {
        val request = ProfileWriteRequest(
            name = "家里 Key",
            endpoint = "https://api.example.test/v1",
            apiKey = "{{SECRET_plq7w1zk}}",
            model = "qwen-plus",
        )

        assertFalse(request.toString().contains("{{SECRET_plq7w1zk}}"))
        assertTrue(request.toString().contains("****"))
    }

    @Test
    fun `未认证访问档案接口返回 401`() = testApplication {
        startAgent(profileRepository = newRepository())

        val responses = listOf(
            pairingClient().get("/api/profiles"),
            pairingClient().post("/api/profiles") { jsonBody(PROFILE_BODY) },
            pairingClient().put("/api/profiles/p1") { jsonBody(PROFILE_BODY) },
            pairingClient().post("/api/profiles/p1/activate"),
            pairingClient().delete("/api/profiles/p1"),
        )

        responses.forEach { response ->
            assertEquals(HttpStatusCode.Unauthorized, response.status)
        }
    }

    @Test
    fun `非局域网 Origin 访问档案接口返回 403`() = testApplication {
        val controller = startAgent(profileRepository = newRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).get("/api/profiles") {
            header(HttpHeaders.Origin, "http://evil.test:8080")
        }

        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertTrue(response.bodyAsText().contains("来源站点"))
    }

    @Test
    fun `档案接口超过限流返回 429`() = testApplication {
        val controller = startAgent(profileRepository = newRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        repeat(30) {
            assertEquals(HttpStatusCode.OK, client.get("/api/profiles").status)
        }
        val limited = client.get("/api/profiles")

        assertEquals(HttpStatusCode.TooManyRequests, limited.status)
        assertTrue(limited.bodyAsText().contains("频繁"))
    }

    @Test
    fun `GET 返回档案摘要且不包含明文 Key`() = testApplication {
        val repository = newRepository()
        repository.saveProfile(profile(id = "p1", apiKey = "{{SECRET_plq7w1zk}}"))
        val controller = startAgent(profileRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).get("/api/profiles")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
        assertEquals("nosniff", response.headers["X-Content-Type-Options"])
        val body = response.bodyAsText()
        assertFalse(body.contains("{{SECRET_plq7w1zk}}"))
        val json = Json.parseToJsonElement(body).jsonObject
        val profiles = json["profiles"]!!.jsonArray
        assertEquals(1, profiles.size)
        val profile = profiles.single().jsonObject
        assertEquals("p1", profile["id"]!!.jsonPrimitive.content)
        assertEquals("true", profile["active"]!!.jsonPrimitive.content)
        assertEquals("true", profile["hasApiKey"]!!.jsonPrimitive.content)
        assertEquals("true", profile["configured"]!!.jsonPrimitive.content)
        val masked = profile["maskedApiKey"]!!.jsonPrimitive.content
        assertTrue(masked.contains("****"))
        assertTrue(masked != "{{SECRET_plq7w1zk}}")
        assertEquals("p1", json["activeProfileId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `POST 创建档案后立即激活并对 Agent 生效`() = testApplication {
        val repository = newRepository()
        val controller = startAgent(profileRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)
        assertNull(controller.llmClient)

        val response = authorizedClient(cookie).post("/api/profiles") { jsonBody(PROFILE_BODY) }

        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertFalse(body.contains("{{SECRET_n4rt8b2c}}"))
        val json = Json.parseToJsonElement(body).jsonObject
        val created = json["profiles"]!!.jsonArray.single().jsonObject
        val createdId = created["id"]!!.jsonPrimitive.content
        assertTrue(createdId.isNotBlank())
        assertEquals(createdId, json["activeProfileId"]!!.jsonPrimitive.content)
        assertEquals("家里 Key", created["name"]!!.jsonPrimitive.content)
        assertEquals("deepseek", created["providerId"]!!.jsonPrimitive.content)
        assertEquals("true", created["active"]!!.jsonPrimitive.content)
        assertNotNull(controller.llmClient)
        assertEquals(createdId, repository.activeProfileId())
        assertEquals("deepseek-chat", repository.activeProfile()?.model)
    }

    @Test
    fun `本地端点允许空 Key 创建档案`() = testApplication {
        val repository = newRepository()
        val controller = startAgent(profileRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/profiles") {
            jsonBody(
                """{"name":"本地 Ollama","endpoint":"http://192.168.1.10:11434/v1","apiKey":"","model":"qwen2.5"}""",
            )
        }

        assertEquals(HttpStatusCode.OK, response.status)
        val created = Json.parseToJsonElement(response.bodyAsText())
            .jsonObject["profiles"]!!.jsonArray.single().jsonObject
        assertEquals("false", created["hasApiKey"]!!.jsonPrimitive.content)
        assertEquals("true", created["configured"]!!.jsonPrimitive.content)
        assertEquals("", repository.activeProfile()?.apiKey)
    }

    @Test
    fun `POST 校验端点、模型、名称和云端 Key 并返回 400`() = testApplication {
        val repository = newRepository()
        val controller = startAgent(profileRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        val badUrl = client.post("/api/profiles") {
            jsonBody("""{"name":"n","endpoint":"ftp://api.example.test","apiKey":"k-123456","model":"m"}""")
        }
        val blankModel = client.post("/api/profiles") {
            jsonBody("""{"name":"n","endpoint":"https://api.example.test/v1","apiKey":"k-123456","model":" "}""")
        }
        val blankName = client.post("/api/profiles") {
            jsonBody("""{"name":" ","endpoint":"https://api.example.test/v1","apiKey":"k-123456","model":"m"}""")
        }
        val missingKey = client.post("/api/profiles") {
            jsonBody("""{"name":"n","endpoint":"https://api.example.test/v1","apiKey":"","model":"m"}""")
        }

        assertEquals(HttpStatusCode.BadRequest, badUrl.status)
        assertEquals(HttpStatusCode.BadRequest, blankModel.status)
        assertEquals(HttpStatusCode.BadRequest, blankName.status)
        assertEquals(HttpStatusCode.BadRequest, missingKey.status)
        assertTrue(badUrl.bodyAsText().contains("http"))
        assertTrue(blankModel.bodyAsText().contains("模型"))
        assertTrue(blankName.bodyAsText().contains("档案名称"))
        assertTrue(missingKey.bodyAsText().contains("API Key"))
        assertTrue(repository.listProfiles().isEmpty())
    }

    @Test
    fun `PUT 更新档案并立即激活且同一主机沿用旧 Key`() = testApplication {
        val repository = newRepository()
        repository.saveProfile(
            profile(id = "p1", endpoint = "https://api.example.test/v1", apiKey = "{{SECRET_plq7w1zk}}"),
        )
        repository.saveProfile(
            profile(id = "p2", endpoint = "https://other.example.test/v1", apiKey = "{{SECRET_8kdm2v3x}}"),
        )
        val controller = startAgent(profileRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)
        assertEquals("p2", repository.activeProfileId())

        val response = authorizedClient(cookie).put("/api/profiles/p1") {
            jsonBody(
                """{"name":"公司 Key","endpoint":"https://api.example.test/v2","apiKey":"","model":"new-model"}""",
            )
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("p1", repository.activeProfileId())
        val updated = assertNotNull(repository.activeProfile())
        assertEquals("公司 Key", updated.name)
        assertEquals("https://api.example.test/v2", updated.endpoint)
        assertEquals("{{SECRET_plq7w1zk}}", updated.apiKey)
        assertEquals("new-model", updated.model)
        assertNotNull(controller.llmClient)
        val body = response.bodyAsText()
        assertFalse(body.contains("{{SECRET_plq7w1zk}}"))
        assertFalse(body.contains("{{SECRET_8kdm2v3x}}"))
    }

    @Test
    fun `PUT 更换主机且未填写 Key 时返回 400 并保留旧档案`() = testApplication {
        val repository = newRepository()
        repository.saveProfile(
            profile(id = "p1", endpoint = "https://old.example.test/v1", apiKey = "{{SECRET_plq7w1zk}}"),
        )
        val controller = startAgent(profileRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).put("/api/profiles/p1") {
            jsonBody(
                """{"name":"p1","endpoint":"https://evil.example.test/v1","apiKey":"","model":"m"}""",
            )
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(response.bodyAsText().contains("重新填写 API Key"))
        assertEquals("https://old.example.test/v1", repository.activeProfile()?.endpoint)
    }

    @Test
    fun `PUT 不存在的档案返回 404`() = testApplication {
        val controller = startAgent(profileRepository = newRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).put("/api/profiles/missing") { jsonBody(PROFILE_BODY) }

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertTrue(response.bodyAsText().contains("不存在"))
    }

    @Test
    fun `激活接口切换生效档案并对 Agent 生效`() = testApplication {
        val repository = newRepository()
        repository.saveProfile(profile(id = "p1", endpoint = "https://first.example.test/v1"))
        repository.saveProfile(profile(id = "p2", endpoint = "https://second.example.test/v1"))
        val controller = startAgent(profileRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)
        assertEquals("p2", repository.activeProfileId())

        val client = authorizedClient(cookie)
        val response = client.post("/api/profiles/p1/activate")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("p1", repository.activeProfileId())
        val firstClient = assertNotNull(controller.llmClient)
        val json = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        assertEquals("p1", json["activeProfileId"]!!.jsonPrimitive.content)

        // 再次切换必须重建客户端，而不是沿用旧档案的实例。
        assertEquals(HttpStatusCode.OK, client.post("/api/profiles/p2/activate").status)
        val secondClient = assertNotNull(controller.llmClient)
        assertNotSame(firstClient, secondClient)
        assertEquals("p2", repository.activeProfileId())
    }

    @Test
    fun `激活不存在的档案返回 404`() = testApplication {
        val controller = startAgent(profileRepository = newRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/profiles/missing/activate")

        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `删除生效档案后自动切换到列表第一份并更新 Agent`() = testApplication {
        val repository = newRepository()
        repository.saveProfile(profile(id = "p1", endpoint = "https://first.example.test/v1"))
        repository.saveProfile(profile(id = "p2", endpoint = "https://second.example.test/v1"))
        val controller = startAgent(profileRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        val response = client.delete("/api/profiles/p2")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("p1", repository.activeProfileId())
        assertNotNull(controller.llmClient)
        val json = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        assertEquals("p1", json["activeProfileId"]!!.jsonPrimitive.content)
        assertEquals(1, json["profiles"]!!.jsonArray.size)
    }

    @Test
    fun `删除最后一份档案后回到未配置`() = testApplication {
        val repository = newRepository()
        repository.saveProfile(profile(id = "p1"))
        val controller = startAgent(profileRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)
        // 先通过激活接口让 Agent 使用该档案，再删除以验证回到未配置。
        assertEquals(
            HttpStatusCode.OK,
            authorizedClient(cookie).post("/api/profiles/p1/activate").status,
        )
        assertNotNull(controller.llmClient)

        val response = authorizedClient(cookie).delete("/api/profiles/p1")

        assertEquals(HttpStatusCode.OK, response.status)
        assertNull(repository.activeProfileId())
        assertNull(controller.llmClient)
        val json = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        assertEquals(0, json["profiles"]!!.jsonArray.size)
        assertEquals(JsonNull, json["activeProfileId"])
    }

    @Test
    fun `删除不存在的档案返回 404`() = testApplication {
        val controller = startAgent(profileRepository = newRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).delete("/api/profiles/missing")

        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `非 JSON 内容类型返回 415`() = testApplication {
        val repository = newRepository()
        repository.saveProfile(profile(id = "p1"))
        val controller = startAgent(profileRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        val postResponse = client.post("/api/profiles") {
            contentType(ContentType.Text.Plain)
            setBody(PROFILE_BODY)
        }
        val putResponse = client.put("/api/profiles/p1") {
            contentType(ContentType.Text.Plain)
            setBody(PROFILE_BODY)
        }

        assertEquals(HttpStatusCode.UnsupportedMediaType, postResponse.status)
        assertEquals(HttpStatusCode.UnsupportedMediaType, putResponse.status)
        assertTrue(postResponse.bodyAsText().contains("application/json"))
    }

    @Test
    fun `非法 JSON 和过大请求体返回 400`() = testApplication {
        val controller = startAgent(profileRepository = newRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        val invalid = client.post("/api/profiles") { jsonBody("{not-json") }
        val tooLarge = client.post("/api/profiles") { jsonBody("x".repeat(20_000)) }

        assertEquals(HttpStatusCode.BadRequest, invalid.status)
        assertEquals(HttpStatusCode.BadRequest, tooLarge.status)
        assertTrue(invalid.bodyAsText().contains("JSON"))
        assertTrue(tooLarge.bodyAsText().contains("过大"))
    }

    @Test
    fun `chunked 超大请求体也返回 400`() = testApplication {
        val controller = startAgent(profileRepository = newRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/profiles") {
            setBody(
                object : OutgoingContent.ReadChannelContent() {
                    override val contentType: ContentType = ContentType.Application.Json
                    override val contentLength: Long? = null
                    override fun readFrom(): ByteReadChannel =
                        ByteReadChannel("x".repeat(20_000))
                },
            )
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(response.bodyAsText().contains("过大"))
    }

    @Test
    fun `档案仓库未初始化时返回 503`() = testApplication {
        val controller = startAgent()
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        assertEquals(HttpStatusCode.ServiceUnavailable, client.get("/api/profiles").status)
        assertEquals(
            HttpStatusCode.ServiceUnavailable,
            client.post("/api/profiles") { jsonBody(PROFILE_BODY) }.status,
        )
        assertEquals(
            HttpStatusCode.ServiceUnavailable,
            client.put("/api/profiles/p1") { jsonBody(PROFILE_BODY) }.status,
        )
        assertEquals(
            HttpStatusCode.ServiceUnavailable,
            client.post("/api/profiles/p1/activate").status,
        )
        assertEquals(
            HttpStatusCode.ServiceUnavailable,
            client.delete("/api/profiles/p1").status,
        )
    }

    @Test
    fun `档案读取失败返回明确的 500`() = testApplication {
        val repository = FaultyProfileRepository(newRepository()).apply { failListProfiles = true }
        val controller = startAgent(profileRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).put("/api/profiles/p1") { jsonBody(PROFILE_BODY) }

        assertEquals(HttpStatusCode.InternalServerError, response.status)
        assertTrue(response.bodyAsText().contains("档案读取失败"))
    }

    @Test
    fun `摘要读取失败返回明确的 500`() = testApplication {
        val repository = FaultyProfileRepository(newRepository()).apply { failListSummaries = true }
        val controller = startAgent(profileRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val getResponse = authorizedClient(cookie).get("/api/profiles")
        val createResponse = authorizedClient(cookie).post("/api/profiles") { jsonBody(PROFILE_BODY) }

        assertEquals(HttpStatusCode.InternalServerError, getResponse.status)
        assertEquals(HttpStatusCode.InternalServerError, createResponse.status)
        assertTrue(getResponse.bodyAsText().contains("档案读取失败"))
    }

    @Test
    fun `生效配置读取失败返回明确的 500`() = testApplication {
        val repository = FaultyProfileRepository(newRepository()).apply { failActiveProfile = true }
        val controller = startAgent(profileRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/profiles") { jsonBody(PROFILE_BODY) }

        assertEquals(HttpStatusCode.InternalServerError, response.status)
        assertTrue(response.bodyAsText().contains("生效配置读取失败"))
    }

    @Test
    fun `切换或删除失败返回明确的 500`() = testApplication {
        val repository = FaultyProfileRepository(newRepository()).apply {
            saveProfile(profile(id = "p1"))
            failActivate = true
            failDelete = true
        }
        val controller = startAgent(profileRepository = repository)
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        val activateResponse = client.post("/api/profiles/p1/activate")
        val deleteResponse = client.delete("/api/profiles/p1")

        assertEquals(HttpStatusCode.InternalServerError, activateResponse.status)
        assertEquals(HttpStatusCode.InternalServerError, deleteResponse.status)
        assertTrue(activateResponse.bodyAsText().contains("档案切换失败"))
        assertTrue(deleteResponse.bodyAsText().contains("档案删除失败"))
    }

    @Test
    fun `仓库校验失败返回 400 和可读消息`() = testApplication {
        val controller = startAgent(profileRepository = ValidationFailingProfileRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/profiles") { jsonBody(PROFILE_BODY) }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(response.bodyAsText().contains("档案名称不能为空"))
    }

    @Test
    fun `保存异常返回 500 且不泄露异常详情`() = testApplication {
        val controller = startAgent(profileRepository = FailingProfileRepository())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/profiles") { jsonBody(PROFILE_BODY) }

        assertEquals(HttpStatusCode.InternalServerError, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains("档案保存失败"))
        assertFalse(body.contains("boom"))
    }

    private fun newRepository(): DefaultProfileRepository =
        DefaultProfileRepository(InMemoryProfileStore(), ReversingProfileCipher())

    private fun profile(
        id: String,
        endpoint: String = "https://api.example.test/v1",
        apiKey: String = "{{SECRET_plq7w1zk}}",
        model: String = "qwen-plus",
    ): LlmProfile = LlmProfile(
        id = id,
        name = "档案$id",
        providerId = null,
        endpoint = endpoint,
        apiKey = apiKey,
        model = model,
    )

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

    private class InMemoryProfileStore : ProfileStore {
        private var snapshot: ProfileSnapshot = ProfileSnapshot()

        override fun load(): ProfileSnapshot = snapshot

        override fun save(snapshot: ProfileSnapshot) {
            this.snapshot = snapshot
        }

        override fun clear() {
            snapshot = ProfileSnapshot()
        }
    }

    private class ReversingProfileCipher : ProfileCipher {
        override fun encrypt(plain: String): String = "enc:" + plain.reversed()

        override fun decrypt(encoded: String): String = encoded.removePrefix("enc:").reversed()

        override fun reset() = Unit
    }

    /** 可按操作注入失败的档案仓库；保存正常走内存实现。 */
    private class FaultyProfileRepository(
        private val delegate: ProfileRepository,
    ) : ProfileRepository {
        var failListProfiles: Boolean = false
        var failListSummaries: Boolean = false
        var failActiveProfile: Boolean = false
        var failActivate: Boolean = false
        var failDelete: Boolean = false

        override fun listProfiles(): List<LlmProfile> =
            if (failListProfiles) error("boom") else delegate.listProfiles()

        override fun listSummaries() = if (failListSummaries) {
            error("boom")
        } else {
            delegate.listSummaries()
        }

        override fun activeProfile(): LlmProfile? =
            if (failActiveProfile) error("boom") else delegate.activeProfile()

        override fun activeProfileId(): String? = delegate.activeProfileId()

        override fun saveProfile(profile: LlmProfile): LlmProfile = delegate.saveProfile(profile)

        override fun activateProfile(id: String): Boolean =
            if (failActivate) error("boom") else delegate.activateProfile(id)

        override fun deleteProfile(id: String): Boolean =
            if (failDelete) error("boom") else delegate.deleteProfile(id)
    }

    private class ValidationFailingProfileRepository : ProfileRepository {
        override fun listProfiles(): List<LlmProfile> = emptyList()

        override fun listSummaries() = emptyList<com.ohmytv.core.settings.LlmProfileSummary>()

        override fun activeProfile(): LlmProfile? = null

        override fun activeProfileId(): String? = null

        override fun saveProfile(profile: LlmProfile): LlmProfile =
            throw com.ohmytv.core.settings.LlmProfileValidationException("档案名称不能为空")

        override fun activateProfile(id: String): Boolean = false

        override fun deleteProfile(id: String): Boolean = false
    }

    private class FailingProfileRepository : ProfileRepository {
        override fun listProfiles(): List<LlmProfile> = emptyList()

        override fun listSummaries() = emptyList<com.ohmytv.core.settings.LlmProfileSummary>()

        override fun activeProfile(): LlmProfile? = null

        override fun activeProfileId(): String? = null

        override fun saveProfile(profile: LlmProfile): LlmProfile =
            throw IllegalStateException("boom")

        override fun activateProfile(id: String): Boolean = false

        override fun deleteProfile(id: String): Boolean = false
    }

    private companion object {
        const val PROFILE_BODY =
            """{"name":"家里 Key","providerId":"deepseek","endpoint":"https://api.deepseek.com","apiKey":"{{SECRET_n4rt8b2c}}","model":"deepseek-chat"}"""
    }
}
