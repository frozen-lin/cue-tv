package com.ohmytv.core.llm

import com.ohmytv.core.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModelCatalogServiceTest {

    private val clock = TestClock()

    @Test
    fun `首次拉取写入缓存，第二次命中缓存`() = runTest {
        val client = FakeCatalogClient(models = listOf("m1", "m2"))
        val service = newService(client)

        val first = service.listModels(query())
        val second = service.listModels(query())

        assertEquals(listOf("m1", "m2"), first.models)
        assertFalse(first.cached)
        assertTrue(second.cached)
        assertEquals(1, client.calls)
    }

    @Test
    fun `缓存十秒后仍然命中，超过十分钟后过期`() = runTest {
        val client = FakeCatalogClient(models = listOf("m1"))
        val service = newService(client)
        service.listModels(query())

        clock.advanceBy(10 * 60 * 1000L - 1L)
        val fresh = service.listModels(query())
        assertTrue(fresh.cached)
        assertEquals(1, client.calls)

        clock.advanceBy(1L)
        val expired = service.listModels(query())
        assertFalse(expired.cached)
        assertEquals(2, client.calls)
    }

    @Test
    fun `手动刷新绕过缓存`() = runTest {
        val client = FakeCatalogClient(models = listOf("m1"))
        val service = newService(client)
        service.listModels(query())

        val refreshed = service.listModels(query(forceRefresh = true))

        assertFalse(refreshed.cached)
        assertEquals(2, client.calls)
    }

    @Test
    fun `失败时返回过期缓存并标记手动输入`() = runTest {
        val client = FakeCatalogClient(models = listOf("cached-model"))
        val service = newService(client)
        service.listModels(query())
        clock.advanceBy(ModelCatalogCache.DEFAULT_TTL_MILLIS + 1L)
        client.error = ModelCatalogException(
            ModelCatalogErrorCode.UNAUTHORIZED,
            "模型目录认证失败（HTTP 401）",
        )

        val result = service.listModels(query())

        assertEquals(listOf("cached-model"), result.models)
        assertTrue(result.cached)
        assertTrue(result.stale)
        assertTrue(result.manualInput)
        assertEquals(ModelCatalogErrorCode.UNAUTHORIZED, result.errorCode)
        assertTrue(result.message!!.contains("401"))
    }

    @Test
    fun `无缓存失败时返回空列表和手动输入提示`() = runTest {
        val client = FakeCatalogClient(error = ModelCatalogException(
            ModelCatalogErrorCode.NETWORK,
            "模型目录网络请求失败",
        ))
        val service = newService(client)

        val result = service.listModels(query())

        assertTrue(result.models.isEmpty())
        assertFalse(result.cached)
        assertFalse(result.stale)
        assertTrue(result.manualInput)
        assertEquals(ModelCatalogErrorCode.NETWORK, result.errorCode)
    }

    @Test
    fun `档案 Key 变化后缓存失效`() = runTest {
        val client = FakeCatalogClient(models = listOf("m1"))
        val service = newService(client)
        service.listModels(query(apiKey = "key-a"))

        service.listModels(query(apiKey = "key-b"))

        assertEquals(2, client.calls)
    }

    @Test
    fun `档案端点变化后缓存失效`() = runTest {
        val client = FakeCatalogClient(models = listOf("m1"))
        val service = newService(client)
        service.listModels(query(endpoint = "https://api.example.test/v1"))

        service.listModels(query(endpoint = "https://api.example.test/v2"))

        assertEquals(2, client.calls)
    }

    @Test
    fun `临时请求不使用缓存`() = runTest {
        val client = FakeCatalogClient(models = listOf("m1"))
        val service = newService(client)

        service.listModels(query(cacheKey = null))
        service.listModels(query(cacheKey = null))

        assertEquals(2, client.calls)
    }

    @Test
    fun `工作区变化后缓存失效`() = runTest {
        val client = FakeCatalogClient(models = listOf("m1"))
        val service = newService(client)

        service.listModels(query(workspaceId = "workspace-1"))
        service.listModels(query(workspaceId = "workspace-2"))

        assertEquals(2, client.calls)
    }

    @Test
    fun `手动刷新失败时仍返回缓存`() = runTest {
        val client = FakeCatalogClient(models = listOf("cached-model"))
        val service = newService(client)
        service.listModels(query())
        client.error = ModelCatalogException(
            ModelCatalogErrorCode.UNAUTHORIZED,
            "模型目录认证失败（HTTP 401）",
        )

        val result = service.listModels(query(forceRefresh = true))

        assertEquals(listOf("cached-model"), result.models)
        assertTrue(result.cached)
        assertTrue(result.stale)
        assertTrue(result.manualInput)
        assertEquals(ModelCatalogErrorCode.UNAUTHORIZED, result.errorCode)
    }

    @Test
    fun `清空缓存后重新拉取`() = runTest {
        val client = FakeCatalogClient(models = listOf("m1"))
        val cache = ModelCatalogCache(clock)
        val service = ModelCatalogService(client, cache, clock)
        service.listModels(query())

        cache.clear()
        service.listModels(query())

        assertEquals(2, client.calls)
    }

    @Test
    fun `取消异常不会被吞掉`() = runTest {
        val client = object : ModelCatalogClient {
            override suspend fun listModels(request: ModelCatalogRequest): List<String> {
                throw CancellationException("已取消")
            }
        }
        val service = newService(client)

        assertFailsWith<CancellationException> {
            service.listModels(query())
        }
    }

    @Test
    fun `查询对象 toString 不包含 Key 明文`() {
        val text = query(apiKey = "super-secret-key").toString()

        assertFalse(text.contains("super-secret-key"))
        assertTrue(text.contains("****"))
    }

    @Test
    fun `空 Key 的指纹稳定且不包含明文`() {
        assertEquals(
            ModelCatalogCache.fingerprint(""),
            ModelCatalogCache.fingerprint(""),
        )
        assertFalse(ModelCatalogCache.fingerprint("secret").contains("secret"))
    }

    private fun newService(client: ModelCatalogClient): ModelCatalogService =
        ModelCatalogService(
            client = client,
            cache = ModelCatalogCache(clock),
            clock = clock,
        )

    private fun query(
        endpoint: String = "https://api.example.test/v1",
        apiKey: String = "key",
        workspaceId: String? = null,
        cacheKey: String? = "profile-1",
        forceRefresh: Boolean = false,
    ): ModelCatalogQuery = ModelCatalogQuery(
        endpoint = endpoint,
        apiKey = apiKey,
        providerId = ModelCatalogProviders.DEEPSEEK,
        workspaceId = workspaceId,
        cacheKey = cacheKey,
        forceRefresh = forceRefresh,
    )

    private class FakeCatalogClient(
        var models: List<String> = emptyList(),
        var error: ModelCatalogException? = null,
    ) : ModelCatalogClient {
        var calls: Int = 0
            private set

        override suspend fun listModels(request: ModelCatalogRequest): List<String> {
            calls += 1
            error?.let { throw it }
            return models
        }
    }

    private class TestClock(private var currentMillis: Long = 1_000L) : Clock {
        override fun nowMillis(): Long = currentMillis

        override suspend fun sleep(ms: Long) {
            currentMillis += ms
        }

        fun advanceBy(ms: Long) {
            currentMillis += ms
        }
    }
}
