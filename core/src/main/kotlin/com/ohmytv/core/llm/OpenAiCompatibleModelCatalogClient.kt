package com.ohmytv.core.llm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.util.logging.Level
import java.util.logging.Logger

private val logger: Logger =
    Logger.getLogger(OpenAiCompatibleModelCatalogClient::class.java.name)

/**
 * OpenAI 兼容的模型目录客户端。
 *
 * - 只使用 [HttpURLConnection]，与聊天客户端保持相同的超时、重定向和响应大小边界。
 * - 只解析 `data[].id`，不信任厂商返回的其他字段。
 * - 日志只记录模型数量和错误分类，绝不记录 API Key、请求头或响应体。
 */
class OpenAiCompatibleModelCatalogClient(
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
    private val dashScopeNativeEndpoint: DashScopeNativeEndpointResolver =
        DashScopeNativeEndpointResolver(::defaultDashScopeNativeEndpoint),
) : ModelCatalogClient {

    init {
        require(connectTimeoutMs > 0) { "连接超时必须大于 0" }
        require(readTimeoutMs > 0) { "读取超时必须大于 0" }
    }

    override suspend fun listModels(request: ModelCatalogRequest): List<String> =
        runInterruptible(Dispatchers.IO) { execute(request) }

    private fun execute(request: ModelCatalogRequest): List<String> {
        val startedAt = System.nanoTime()
        try {
            validateEndpoint(request.endpoint)
            val provider = ModelCatalogProviders.classify(request.providerId, request.endpoint)
            val models = when (provider) {
                ModelCatalogProvider.ZHIPU -> throw ModelCatalogException(
                    ModelCatalogErrorCode.MANUAL_INPUT_REQUIRED,
                    "智谱未提供模型列表接口，请手动输入模型名",
                )

                ModelCatalogProvider.DASHSCOPE -> listDashScopeModels(request)
                else -> {
                    val url = buildOpenAiUrl(request.endpoint, provider)
                    parseOpenAiModels(get(url, request.apiKey))
                }
            }
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
            logger.info("模型目录拉取完成：模型数=${models.size}，耗时=${elapsedMs}ms")
            return models
        } catch (error: ModelCatalogException) {
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
            logger.log(
                Level.WARNING,
                "模型目录拉取失败：分类=${error.errorCode}，耗时=${elapsedMs}ms",
            )
            throw error
        }
    }

    private fun validateEndpoint(endpoint: String) {
        val trimmed = endpoint.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            throw ModelCatalogException(
                ModelCatalogErrorCode.BAD_RESPONSE,
                "模型目录端点必须是 http:// 或 https:// 地址",
            )
        }
        val uri = runCatching { URI(trimmed) }.getOrNull()
        if (uri?.host.isNullOrBlank()) {
            throw ModelCatalogException(
                ModelCatalogErrorCode.BAD_RESPONSE,
                "模型目录端点缺少合法主机名",
            )
        }
    }

    private fun buildOpenAiUrl(endpoint: String, provider: ModelCatalogProvider): String {
        val base = ModelCatalogProviders.modelCatalogUrl(endpoint.trim())
        return when (provider) {
            // 硅基流动支持按类型过滤，降低向量和语音模型的噪声。
            ModelCatalogProvider.SILICONFLOW -> "$base?sub_type=chat"
            else -> base
        }
    }

    /**
     * DashScope 兼容模式没有官方模型列表；先尝试兼容 `/models`，
     * 失败后回退原生接口。原生接口仍失败或缺少 Workspace ID 时提示手动输入。
     */
    private fun listDashScopeModels(request: ModelCatalogRequest): List<String> {
        val compatibleUrl = ModelCatalogProviders.modelCatalogUrl(request.endpoint.trim())
        val compatibleError = try {
            return parseOpenAiModels(get(compatibleUrl, request.apiKey))
        } catch (error: ModelCatalogException) {
            // 只有“接口不存在/响应异常/空目录”才回退；认证失败、超时和网络错误直接返回，
            // 避免把同一个 Key 发往第二个主机，或重复等待一次超时。
            if (error.errorCode != ModelCatalogErrorCode.BAD_RESPONSE &&
                error.errorCode != ModelCatalogErrorCode.EMPTY_CATALOG
            ) {
                throw error
            }
            error
        }
        val region = ModelCatalogProviders.dashScopeRegion(request.endpoint)
        val workspaceId = if (region == DashScopeRegion.CHINA) request.workspaceId else null
        val nativeUrl = dashScopeNativeEndpoint.resolve(workspaceId, region)
            ?: throw ModelCatalogException(
                ModelCatalogErrorCode.MANUAL_INPUT_REQUIRED,
                "DashScope 模型目录拉取失败，请手动输入模型名",
                compatibleError,
            )
        return try {
            fetchDashScopeNative(nativeUrl, request.apiKey)
        } catch (error: CancellationException) {
            throw error
        } catch (error: ModelCatalogException) {
            // 原生接口仍不可用且属于“接口不存在/响应异常/空目录”时，才引导手输；
            // 认证、超时、网络和响应过大保留原错误分类，方便前端展示真实原因。
            if (error.errorCode == ModelCatalogErrorCode.BAD_RESPONSE ||
                error.errorCode == ModelCatalogErrorCode.EMPTY_CATALOG
            ) {
                throw ModelCatalogException(
                    ModelCatalogErrorCode.MANUAL_INPUT_REQUIRED,
                    "DashScope 模型目录拉取失败，请手动输入模型名",
                    error,
                )
            }
            throw error
        } catch (error: Exception) {
            throw ModelCatalogException(
                ModelCatalogErrorCode.MANUAL_INPUT_REQUIRED,
                "DashScope 模型目录拉取失败，请手动输入模型名",
                error,
            )
        }
    }

    private fun fetchDashScopeNative(baseUrl: String, apiKey: String): List<String> {
        val models = mutableListOf<String>()
        var page = 1
        while (page <= MAX_DASH_SCOPE_PAGES) {
            val separator = if ('?' in baseUrl) '&' else '?'
            val url = "$baseUrl${separator}capabilities=TG&page_no=$page&page_size=$DASH_SCOPE_PAGE_SIZE"
            val parsed = parseDashScopePage(get(url, apiKey))
            models += parsed.models
            if (models.size > MAX_MODELS) {
                throw ModelCatalogException(
                    ModelCatalogErrorCode.TOO_LARGE,
                    "模型目录条目过多，请手动输入模型名",
                )
            }
            val reachedTotal = parsed.total != null && models.size >= parsed.total
            // 官方返回 total 时以 total 为准；没有 total 时用短页判断最后一页。
            if (parsed.models.isEmpty() ||
                reachedTotal ||
                (parsed.total == null && parsed.models.size < DASH_SCOPE_PAGE_SIZE)
            ) {
                break
            }
            page += 1
        }
        val distinct = models.distinct()
        if (distinct.isEmpty()) {
            throw ModelCatalogException(
                ModelCatalogErrorCode.EMPTY_CATALOG,
                "模型目录为空，请手动输入模型名",
            )
        }
        return distinct
    }

    private fun parseOpenAiModels(body: String): List<String> {
        val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw ModelCatalogException(
                ModelCatalogErrorCode.BAD_RESPONSE,
                "模型目录响应不是合法 JSON",
            )
        val data = root["data"] as? JsonArray
            ?: throw ModelCatalogException(
                ModelCatalogErrorCode.BAD_RESPONSE,
                "模型目录响应缺少 data",
            )
        val models = data.mapNotNull { element ->
            val id = ((element as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull
            id?.trim()?.takeIf { it.isNotEmpty() }
        }.distinct()
        if (models.isEmpty()) {
            throw ModelCatalogException(
                ModelCatalogErrorCode.EMPTY_CATALOG,
                "模型目录为空，请手动输入模型名",
            )
        }
        if (models.size > MAX_MODELS) {
            throw ModelCatalogException(
                ModelCatalogErrorCode.TOO_LARGE,
                "模型目录条目过多，请手动输入模型名",
            )
        }
        return models
    }

    private fun parseDashScopePage(body: String): DashScopePage {
        val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw ModelCatalogException(
                ModelCatalogErrorCode.BAD_RESPONSE,
                "DashScope 模型目录响应不是合法 JSON",
            )
        val output = root["output"] as? JsonObject
            ?: throw ModelCatalogException(
                ModelCatalogErrorCode.BAD_RESPONSE,
                "DashScope 模型目录响应缺少 output",
            )
        val models = output["models"] as? JsonArray
            ?: throw ModelCatalogException(
                ModelCatalogErrorCode.BAD_RESPONSE,
                "DashScope 模型目录响应缺少 models",
            )
        val ids = models.mapNotNull { element ->
            val id = ((element as? JsonObject)?.get("model") as? JsonPrimitive)?.contentOrNull
            id?.trim()?.takeIf { it.isNotEmpty() }
        }
        val total = (output["total"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
        return DashScopePage(models = ids, total = total)
    }

    private fun get(url: String, apiKey: String): String {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                // 不跟随重定向，避免 Authorization 被带到其他主机。
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
                // 本地端点不填 Key 时不发送 Authorization 头。
                if (apiKey.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $apiKey")
                }
            }
            val status = connection.responseCode
            if (status in 200..299) {
                return readBody(connection.inputStream, MAX_RESPONSE_BYTES)
            }
            // 错误响应只读取有限字节，避免恶意端点用超大错误页耗尽内存。
            runCatching {
                connection.errorStream?.let { stream ->
                    readBody(stream, MAX_ERROR_BYTES)
                }
            }
            throw mapHttpError(status)
        } catch (error: ModelCatalogException) {
            throw error
        } catch (error: SocketTimeoutException) {
            throw ModelCatalogException(
                ModelCatalogErrorCode.TIMEOUT,
                "模型目录请求超时",
                error,
            )
        } catch (error: InterruptedIOException) {
            throw CancellationException("模型目录请求已取消")
        } catch (error: IOException) {
            throw ModelCatalogException(
                ModelCatalogErrorCode.NETWORK,
                "模型目录网络请求失败",
                error,
            )
        } finally {
            connection?.disconnect()
        }
    }

    private fun readBody(stream: InputStream, limit: Int): String {
        stream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(READ_BUFFER_BYTES)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) {
                    break
                }
                total += read
                if (total > limit) {
                    throw ModelCatalogException(
                        ModelCatalogErrorCode.TOO_LARGE,
                        "模型目录响应过大",
                    )
                }
                output.write(buffer, 0, read)
            }
            return output.toString(Charsets.UTF_8.name())
        }
    }

    private fun mapHttpError(status: Int): ModelCatalogException = when {
        status in 300..399 -> ModelCatalogException(
            ModelCatalogErrorCode.BAD_RESPONSE,
            "模型目录端点返回重定向（HTTP $status），已拒绝跟随",
        )

        status == 401 || status == 403 -> ModelCatalogException(
            ModelCatalogErrorCode.UNAUTHORIZED,
            "模型目录认证失败（HTTP $status）",
        )

        status == 404 -> ModelCatalogException(
            ModelCatalogErrorCode.BAD_RESPONSE,
            "模型目录接口不存在（HTTP 404）",
        )

        status == 408 || status == 504 -> ModelCatalogException(
            ModelCatalogErrorCode.TIMEOUT,
            "模型目录请求超时（HTTP $status）",
        )

        status >= 500 -> ModelCatalogException(
            ModelCatalogErrorCode.BAD_RESPONSE,
            "模型目录服务端错误（HTTP $status）",
        )

        else -> ModelCatalogException(
            ModelCatalogErrorCode.BAD_RESPONSE,
            "模型目录请求失败（HTTP $status）",
        )
    }

    private data class DashScopePage(
        val models: List<String>,
        val total: Int?,
    )

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS: Int = 10_000
        const val DEFAULT_READ_TIMEOUT_MS: Int = 15_000
        /** 防止恶意或异常端点用超大响应耗尽电视内存。 */
        const val MAX_RESPONSE_BYTES: Int = 2 * 1024 * 1024
        const val MAX_MODELS: Int = 2_000
        const val DASH_SCOPE_PAGE_SIZE: Int = 100
        const val MAX_DASH_SCOPE_PAGES: Int = 20
        private const val MAX_ERROR_BYTES: Int = 64 * 1024
        private const val READ_BUFFER_BYTES: Int = 8 * 1024
    }
}
