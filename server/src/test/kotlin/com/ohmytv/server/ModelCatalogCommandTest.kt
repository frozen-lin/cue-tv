package com.ohmytv.server
import com.ohmytv.server.routes.ModelCatalogRequestDto

import com.ohmytv.core.llm.ModelCatalogClient
import com.ohmytv.core.llm.ModelCatalogErrorCode
import com.ohmytv.core.llm.ModelCatalogException
import com.ohmytv.core.llm.ModelCatalogGateway
import com.ohmytv.core.llm.ModelCatalogQuery
import com.ohmytv.core.llm.ModelCatalogRequest
import com.ohmytv.core.llm.ModelCatalogResult
import com.ohmytv.core.llm.ModelCatalogService
import com.ohmytv.core.llm.ModelCatalogCache
import com.ohmytv.core.settings.DefaultProfileRepository
import com.ohmytv.core.settings.LlmProfile
import com.ohmytv.core.settings.ProfileCipher
import com.ohmytv.core.settings.ProfileRepository
import com.ohmytv.core.settings.ProfileSnapshot
import com.ohmytv.core.settings.ProfileStore
import com.ohmytv.testkit.FakeClock
import io.ktor.client.HttpClient
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ModelCatalogCommandTest {

    @Test
    fun `未认证访问模型目录返回 401`() = testApplication {
        startAgent(modelCatalog = FakeCatalogGateway())

        assertEquals(
            HttpStatusCode.Unauthorized,
            pairingClient().post("/api/models") { jsonBody(TEMP_BODY) }.status,
        )
    }

    @Test
    fun `非局域网 Origin 返回 403`() = testApplication {
        val controller = startAgent(modelCatalog = FakeCatalogGateway())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/models") {
            header(HttpHeaders.Origin, "http://evil.test:8080")
            jsonBody(TEMP_BODY)
        }

        assertEquals(HttpStatusCode.Forbidden, response.status)
    }

    @Test
    fun `模型目录接口超过限流返回 429`() = testApplication {
        val controller = startAgent(modelCatalog = FakeCatalogGateway())
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        repeat(30) {
            assertEquals(HttpStatusCode.OK, client.post("/api/models") { jsonBody(TEMP_BODY) }.status)
        }
        val limited = client.post("/api/models") { jsonBody(TEMP_BODY) }

        assertEquals(HttpStatusCode.TooManyRequests, limited.status)
        assertTrue(limited.bodyAsText().contains("频繁"))
    }

    @Test
    fun `临时 Key 请求转发到模型目录服务且响应不泄露 Key`() = testApplication {
        val gateway = FakeCatalogGateway(
            result = ModelCatalogResult(
                models = listOf("model-a", "model-b"),
                cached = false,
                fetchedAtMillis = 42L,
            ),
        )
        val controller = startAgent(modelCatalog = gateway)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/models") {
            jsonBody(
                """{"endpoint":"https://api.example.test/v1","apiKey":"sk-super-secret-1234",""" +
                    """"providerId":"deepseek","workspaceId":"workspace-1"}""",
            )
        }

        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertFalse(body.contains("sk-super-secret-1234"))
        val json = Json.parseToJsonElement(body).jsonObject
        assertEquals(
            listOf("model-a", "model-b"),
            json["models"]?.jsonArray?.map { it.jsonPrimitive.content },
        )
        assertEquals("false", json["cached"]?.jsonPrimitive?.content)
        assertEquals("false", json["manualInput"]?.jsonPrimitive?.content)

        val query = assertNotNull(gateway.lastQuery)
        assertEquals("https://api.example.test/v1", query.endpoint)
        assertEquals("sk-super-secret-1234", query.apiKey)
        assertEquals("deepseek", query.providerId)
        assertEquals("workspace-1", query.workspaceId)
        assertEquals(null, query.cacheKey)
        assertFalse(query.forceRefresh)
    }

    @Test
    fun `本地端点允许空 Key`() = testApplication {
        val gateway = FakeCatalogGateway()
        val controller = startAgent(modelCatalog = gateway)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/models") {
            jsonBody(
                """{"endpoint":"http://192.168.1.10:11434/v1","apiKey":"","providerId":"ollama"}""",
            )
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("", assertNotNull(gateway.lastQuery).apiKey)
    }

    @Test
    fun `云端端点空 Key 返回 400`() = testApplication {
        val gateway = FakeCatalogGateway()
        val controller = startAgent(modelCatalog = gateway)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/models") {
            jsonBody("""{"endpoint":"https://api.example.test/v1","apiKey":""}""")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(response.bodyAsText().contains("API Key"))
        assertEquals(null, gateway.lastQuery)
    }

    @Test
    fun `非法端点和非法 WorkspaceId 返回 400`() = testApplication {
        val controller = startAgent(modelCatalog = FakeCatalogGateway())
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        val badEndpoint = client.post("/api/models") {
            jsonBody("""{"endpoint":"ftp://api.example.test","apiKey":"key"}""")
        }
        val badWorkspace = client.post("/api/models") {
            jsonBody(
                """{"endpoint":"https://api.example.test/v1","apiKey":"key",""" +
                    """"providerId":"dashscope","workspaceId":"bad/../host"}""",
            )
        }

        assertEquals(HttpStatusCode.BadRequest, badEndpoint.status)
        assertEquals(HttpStatusCode.BadRequest, badWorkspace.status)
    }

    @Test
    fun `档案 ID 过长返回 400`() = testApplication {
        val controller = startAgent(modelCatalog = FakeCatalogGateway())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/models") {
            jsonBody("""{"profileId":"${"p".repeat(129)}"}""")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(response.bodyAsText().contains("档案 ID"))
    }

    @Test
    fun `已保存档案缺少 API Key 返回 400`() = testApplication {
        val profiles = FakeProfileRepository(
            listOf(
                LlmProfile(
                    id = "p1",
                    name = "缺少 Key",
                    providerId = "deepseek",
                    endpoint = "https://api.example.test/v1",
                    apiKey = "",
                    model = "model",
                ),
            ),
        )
        val controller = startAgent(
            profileRepository = profiles,
            modelCatalog = FakeCatalogGateway(),
        )
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/models") {
            jsonBody("""{"profileId":"p1"}""")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(response.bodyAsText().contains("API Key"))
    }

    @Test
    fun `过长的临时 Key 和厂商标识返回 400`() = testApplication {
        val controller = startAgent(modelCatalog = FakeCatalogGateway())
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        val longKey = client.post("/api/models") {
            jsonBody(
                """{"endpoint":"https://api.example.test/v1","apiKey":"${"k".repeat(4_097)}"}""",
            )
        }
        val longProvider = client.post("/api/models") {
            jsonBody(
                """{"endpoint":"https://api.example.test/v1","apiKey":"key",""" +
                    """"providerId":"${"p".repeat(101)}"}""",
            )
        }

        assertEquals(HttpStatusCode.BadRequest, longKey.status)
        assertEquals(HttpStatusCode.BadRequest, longProvider.status)
        assertTrue(longKey.bodyAsText().contains("API Key"))
        assertTrue(longProvider.bodyAsText().contains("厂商"))
    }

    @Test
    fun `非法 JSON、非 JSON 内容类型和超大请求体返回 400 或 415`() = testApplication {
        val controller = startAgent(modelCatalog = FakeCatalogGateway())
        val cookie = pairingClient().pairAndGetCookie(controller)
        val client = authorizedClient(cookie)

        val invalid = client.post("/api/models") { jsonBody("{not-json") }
        val wrongType = client.post("/api/models") {
            contentType(ContentType.Text.Plain)
            setBody(TEMP_BODY)
        }
        val tooLarge = client.post("/api/models") { jsonBody("x".repeat(9_000)) }

        assertEquals(HttpStatusCode.BadRequest, invalid.status)
        assertEquals(HttpStatusCode.UnsupportedMediaType, wrongType.status)
        assertEquals(HttpStatusCode.BadRequest, tooLarge.status)
    }

    @Test
    fun `已保存档案使用解密后的 Key 且不返回明文`() = testApplication {
        val store = InMemoryProfileStore()
        val profiles = DefaultProfileRepository(store, Base64Cipher())
        profiles.saveProfile(
            LlmProfile(
                id = "p1",
                name = "公司 Key",
                providerId = "deepseek",
                endpoint = "https://api.example.test/v1",
                apiKey = "sk-super-secret-1234",
                model = "deepseek-chat",
            ),
        )
        assertFalse(store.snapshot.profiles.single().encryptedApiKey.contains("sk-super-secret-1234"))
        val gateway = FakeCatalogGateway()
        val controller = startAgent(
            profileRepository = profiles,
            modelCatalog = gateway,
        )
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/models") {
            jsonBody("""{"profileId":"p1","refresh":true}""")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertFalse(body.contains("sk-super-secret-1234"))
        val query = assertNotNull(gateway.lastQuery)
        assertEquals("https://api.example.test/v1", query.endpoint)
        assertEquals("sk-super-secret-1234", query.apiKey)
        assertEquals("deepseek", query.providerId)
        assertEquals("p1", query.cacheKey)
        assertTrue(query.forceRefresh)
    }

    @Test
    fun `不存在的档案返回 404`() = testApplication {
        val profiles = DefaultProfileRepository(InMemoryProfileStore(), Base64Cipher())
        val controller = startAgent(profileRepository = profiles, modelCatalog = FakeCatalogGateway())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/models") {
            jsonBody("""{"profileId":"missing"}""")
        }

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertTrue(response.bodyAsText().contains("不存在"))
    }

    @Test
    fun `档案存储未初始化返回 503`() = testApplication {
        val controller = startAgent(modelCatalog = FakeCatalogGateway())
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/models") {
            jsonBody("""{"profileId":"p1"}""")
        }

        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
    }

    @Test
    fun `上游失败返回手动输入提示`() = testApplication {
        val gateway = FakeCatalogGateway(
            result = ModelCatalogResult(
                models = emptyList(),
                cached = false,
                fetchedAtMillis = 0L,
                manualInput = true,
                errorCode = ModelCatalogErrorCode.UNAUTHORIZED,
                message = "模型目录认证失败（HTTP 401）",
            ),
        )
        val controller = startAgent(modelCatalog = gateway)
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = authorizedClient(cookie).post("/api/models") { jsonBody(TEMP_BODY) }

        assertEquals(HttpStatusCode.OK, response.status)
        val json = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        assertEquals("true", json["manualInput"]?.jsonPrimitive?.content)
        assertEquals("UNAUTHORIZED", json["code"]?.jsonPrimitive?.content)
        assertTrue(json["message"]?.jsonPrimitive?.content.orEmpty().contains("401"))
    }

    @Test
    fun `真实服务按档案缓存十分钟并支持手动刷新`() = testApplication {
        val clock = FakeClock()
        val client = CountingCatalogClient()
        val service = ModelCatalogService(
            client = client,
            cache = ModelCatalogCache(clock),
            clock = clock,
        )
        val profiles = DefaultProfileRepository(InMemoryProfileStore(), Base64Cipher())
        profiles.saveProfile(
            LlmProfile(
                id = "p1",
                name = "缓存档案",
                providerId = "deepseek",
                endpoint = "https://api.example.test/v1",
                apiKey = "key",
                model = "model",
            ),
        )
        val controller = startAgent(
            clock = clock,
            profileRepository = profiles,
            modelCatalog = service,
        )
        val cookie = pairingClient().pairAndGetCookie(controller)
        val http = authorizedClient(cookie)

        val first = http.post("/api/models") { jsonBody("""{"profileId":"p1"}""") }
        val second = http.post("/api/models") { jsonBody("""{"profileId":"p1"}""") }

        assertEquals(HttpStatusCode.OK, first.status)
        assertEquals("false", field(first.bodyAsText(), "cached"))
        assertEquals("true", field(second.bodyAsText(), "cached"))
        assertEquals(1, client.calls)

        clock.advanceBy(10 * 60 * 1000L + 1L)
        val expired = http.post("/api/models") { jsonBody("""{"profileId":"p1"}""") }
        assertEquals("false", field(expired.bodyAsText(), "cached"))
        assertEquals(2, client.calls)

        val refreshed = http.post("/api/models") {
            jsonBody("""{"profileId":"p1","refresh":true}""")
        }
        assertEquals("false", field(refreshed.bodyAsText(), "cached"))
        assertEquals(3, client.calls)
    }

    @Test
    fun `真实服务拉取失败时保留缓存`() = testApplication {
        val clock = FakeClock()
        val client = CountingCatalogClient()
        val service = ModelCatalogService(
            client = client,
            cache = ModelCatalogCache(clock),
            clock = clock,
        )
        val profiles = DefaultProfileRepository(InMemoryProfileStore(), Base64Cipher())
        profiles.saveProfile(
            LlmProfile(
                id = "p1",
                name = "缓存档案",
                providerId = "deepseek",
                endpoint = "https://api.example.test/v1",
                apiKey = "key",
                model = "model",
            ),
        )
        val controller = startAgent(
            clock = clock,
            profileRepository = profiles,
            modelCatalog = service,
        )
        val cookie = pairingClient().pairAndGetCookie(controller)
        val http = authorizedClient(cookie)
        http.post("/api/models") { jsonBody("""{"profileId":"p1"}""") }
        clock.advanceBy(10 * 60 * 1000L + 1L)
        client.error = ModelCatalogException(
            ModelCatalogErrorCode.TIMEOUT,
            "模型目录请求超时",
        )

        val response = http.post("/api/models") { jsonBody("""{"profileId":"p1"}""") }

        assertEquals(HttpStatusCode.OK, response.status)
        val json = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        assertEquals(
            listOf("cached-model"),
            json["models"]?.jsonArray?.map { it.jsonPrimitive.content },
        )
        assertEquals("true", json["stale"]?.jsonPrimitive?.content)
        assertEquals("true", json["manualInput"]?.jsonPrimitive?.content)
        assertEquals("TIMEOUT", json["code"]?.jsonPrimitive?.content)
    }

    @Test
    fun `请求 DTO 的 toString 不包含明文 Key`() {
        val dto = ModelCatalogRequestDto(
            endpoint = "https://api.example.test/v1",
            apiKey = "super-secret-key",
        )

        assertFalse(dto.toString().contains("super-secret-key"))
        assertTrue(dto.toString().contains("****"))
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

    private fun field(body: String, name: String): String? =
        Json.parseToJsonElement(body).jsonObject[name]?.jsonPrimitive?.content

    private class FakeCatalogGateway(
        var result: ModelCatalogResult = ModelCatalogResult(
            models = listOf("model-a"),
            cached = false,
            fetchedAtMillis = 1L,
        ),
    ) : ModelCatalogGateway {
        var lastQuery: ModelCatalogQuery? = null

        override suspend fun listModels(query: ModelCatalogQuery): ModelCatalogResult {
            lastQuery = query
            return result
        }
    }

    private class CountingCatalogClient : ModelCatalogClient {
        var calls: Int = 0
            private set
        var error: ModelCatalogException? = null

        override suspend fun listModels(request: ModelCatalogRequest): List<String> {
            calls += 1
            error?.let { throw it }
            return listOf("cached-model")
        }
    }

    private class FakeProfileRepository(
        private val profiles: List<LlmProfile>,
    ) : ProfileRepository {
        override fun listProfiles(): List<LlmProfile> = profiles

        override fun listSummaries() = profiles.map { it.toSummary(isActive = false) }

        override fun activeProfile(): LlmProfile? = profiles.firstOrNull()

        override fun activeProfileId(): String? = profiles.firstOrNull()?.id

        override fun saveProfile(profile: LlmProfile): LlmProfile = profile

        override fun activateProfile(id: String): Boolean = profiles.any { it.id == id }

        override fun deleteProfile(id: String): Boolean = false
    }

    private class InMemoryProfileStore(
        var snapshot: ProfileSnapshot = ProfileSnapshot(),
    ) : ProfileStore {
        override fun load(): ProfileSnapshot = snapshot

        override fun save(snapshot: ProfileSnapshot) {
            this.snapshot = snapshot
        }

        override fun clear() {
            snapshot = ProfileSnapshot()
        }
    }

    private class Base64Cipher : ProfileCipher {
        override fun encrypt(plain: String): String =
            Base64.getEncoder().encodeToString(plain.toByteArray(Charsets.UTF_8))

        override fun decrypt(encoded: String): String =
            String(Base64.getDecoder().decode(encoded), Charsets.UTF_8)

        override fun reset() = Unit
    }

    private companion object {
        const val TEMP_BODY =
            """{"endpoint":"https://api.example.test/v1","apiKey":"sk-super-secret-1234"}"""
    }
}
