package com.ohmytv.core.llm

import com.ohmytv.core.settings.LlmSettings
import com.ohmytv.core.time.Clock
import java.security.MessageDigest

/** 服务端解析后的模型目录请求；[cacheKey] 非空时按档案缓存。 */
data class ModelCatalogQuery(
    val endpoint: String,
    val apiKey: String = "",
    val providerId: String? = null,
    val workspaceId: String? = null,
    val cacheKey: String? = null,
    val forceRefresh: Boolean = false,
) {
    /** 避免 data class 默认 toString 把 API Key 明文带进日志或异常信息。 */
    override fun toString(): String =
        "ModelCatalogQuery(endpoint=$endpoint, apiKey=${LlmSettings.maskApiKey(apiKey)}, " +
            "providerId=$providerId, workspaceId=$workspaceId, cacheKey=$cacheKey, " +
            "forceRefresh=$forceRefresh)"
}

/** 模型目录结果；失败时保留 [models] 中的过期缓存并标记 [manualInput]。 */
data class ModelCatalogResult(
    val models: List<String>,
    val cached: Boolean,
    val stale: Boolean = false,
    val fetchedAtMillis: Long = 0L,
    val manualInput: Boolean = false,
    val errorCode: ModelCatalogErrorCode? = null,
    val message: String? = null,
)

/** 缓存键包含档案、端点、工作区和 Key 指纹；任一变化后自然失效。 */
data class ModelCatalogCacheKey(
    val profileId: String,
    val endpoint: String,
    val providerId: String?,
    val workspaceId: String?,
    val apiKeyFingerprint: String,
)

data class CachedModelCatalog(
    val models: List<String>,
    val fetchedAtMillis: Long,
)

/**
 * 按档案的模型目录缓存，默认 10 分钟。
 *
 * 过期条目不会立即删除，拉取失败时仍可作为过期缓存返回；
 * 同一档案写入新条目时会清掉旧端点或旧 Key 的条目，避免缓存无界增长。
 */
class ModelCatalogCache(
    private val clock: Clock,
    private val ttlMillis: Long = DEFAULT_TTL_MILLIS,
) {
    private val entries = mutableMapOf<ModelCatalogCacheKey, CachedModelCatalog>()

    init {
        require(ttlMillis > 0) { "模型目录缓存有效期必须大于 0" }
    }

    /** 只返回未过期条目。 */
    fun get(key: ModelCatalogCacheKey): CachedModelCatalog? = synchronized(entries) {
        val entry = entries[key] ?: return@synchronized null
        if (clock.nowMillis() - entry.fetchedAtMillis < ttlMillis) entry else null
    }

    /** 返回任意条目，包括已过期缓存；仅在拉取失败时使用。 */
    fun getStale(key: ModelCatalogCacheKey): CachedModelCatalog? = synchronized(entries) {
        entries[key]
    }

    fun put(key: ModelCatalogCacheKey, models: List<String>) = synchronized(entries) {
        entries.keys.removeAll { existing ->
            existing.profileId == key.profileId && existing != key
        }
        entries[key] = CachedModelCatalog(
            models = models,
            fetchedAtMillis = clock.nowMillis(),
        )
    }

    fun clear() = synchronized(entries) {
        entries.clear()
    }

    companion object {
        const val DEFAULT_TTL_MILLIS: Long = 10 * 60 * 1000L

        /** 只保存不可逆指纹，缓存键中不出现 API Key 明文。 */
        fun fingerprint(apiKey: String): String {
            if (apiKey.isEmpty()) {
                return ""
            }
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(apiKey.toByteArray(Charsets.UTF_8))
            return digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
        }
    }
}

/** 模型目录入口；服务端路由只依赖该接口，测试可注入假实现。 */
interface ModelCatalogGateway {
    suspend fun listModels(query: ModelCatalogQuery): ModelCatalogResult
}

/**
 * 模型目录服务：缓存命中、手动刷新和失败回退都在这里收敛。
 *
 * 缓存只对已保存档案生效（[ModelCatalogQuery.cacheKey] 非空）；
 * 临时 Key 请求不落缓存，避免把未保存的凭证留在内存中。
 */
class ModelCatalogService(
    private val client: ModelCatalogClient,
    private val cache: ModelCatalogCache,
    private val clock: Clock,
) : ModelCatalogGateway {

    override suspend fun listModels(query: ModelCatalogQuery): ModelCatalogResult {
        val cacheKey = query.cacheKey
            ?.takeIf { it.isNotBlank() }
            ?.let { profileId ->
                ModelCatalogCacheKey(
                    profileId = profileId,
                    endpoint = query.endpoint.trim(),
                    providerId = query.providerId,
                    // workspaceId 由请求临时传入，切换工作区后必须重新拉取。
                    workspaceId = query.workspaceId?.trim()?.takeIf { it.isNotEmpty() },
                    apiKeyFingerprint = ModelCatalogCache.fingerprint(query.apiKey.trim()),
                )
            }
        if (cacheKey != null && !query.forceRefresh) {
            cache.get(cacheKey)?.let { entry ->
                return ModelCatalogResult(
                    models = entry.models,
                    cached = true,
                    fetchedAtMillis = entry.fetchedAtMillis,
                )
            }
        }
        return try {
            val models = client.listModels(
                ModelCatalogRequest(
                    endpoint = query.endpoint,
                    apiKey = query.apiKey,
                    providerId = query.providerId,
                    workspaceId = query.workspaceId,
                ),
            )
            val fetchedAtMillis = clock.nowMillis()
            if (cacheKey != null) {
                cache.put(cacheKey, models)
            }
            ModelCatalogResult(
                models = models,
                cached = false,
                fetchedAtMillis = fetchedAtMillis,
            )
        } catch (error: ModelCatalogException) {
            val stale = cacheKey?.let { cache.getStale(it) }
            ModelCatalogResult(
                models = stale?.models.orEmpty(),
                cached = stale != null,
                stale = stale != null,
                fetchedAtMillis = stale?.fetchedAtMillis ?: 0L,
                manualInput = true,
                errorCode = error.errorCode,
                message = error.message,
            )
        }
    }
}
