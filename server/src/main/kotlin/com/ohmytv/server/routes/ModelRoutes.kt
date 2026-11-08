package com.ohmytv.server.routes
import com.ohmytv.server.TvAgentConfig
import com.ohmytv.server.TvAgentController
import com.ohmytv.server.support.authorizeProtectedRequest
import com.ohmytv.server.support.respondApiError
import com.ohmytv.server.support.respondJson
import com.ohmytv.server.support.routeJson

import com.ohmytv.core.llm.ModelCatalogProviders
import com.ohmytv.core.llm.ModelCatalogQuery
import com.ohmytv.core.llm.ModelCatalogResult
import com.ohmytv.core.settings.LlmEndpoint
import com.ohmytv.core.settings.LlmProfileValidator
import com.ohmytv.core.settings.LlmSettings
import com.ohmytv.core.settings.LlmSettingsValidator
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.request.contentLength
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveText
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable

private const val MAX_MODELS_BODY_BYTES: Int = 8 * 1024

/**
 * 模型目录请求。
 *
 * - [profileId] 非空时使用已保存档案的端点和解密后的 Key。
 * - 否则使用临时 [endpoint] 和 [apiKey]，不落缓存。
 * - [refresh] 为 true 时绕过 10 分钟缓存。
 */
@Serializable
internal data class ModelCatalogRequestDto(
    val profileId: String? = null,
    val providerId: String? = null,
    val endpoint: String = "",
    val apiKey: String = "",
    val workspaceId: String? = null,
    val refresh: Boolean = false,
) {
    /** 避免默认 toString 把临时 API Key 带进日志或异常信息。 */
    override fun toString(): String =
        "ModelCatalogRequestDto(profileId=$profileId, providerId=$providerId, " +
            "endpoint=$endpoint, apiKey=${LlmSettings.maskApiKey(apiKey)}, " +
            "workspaceId=$workspaceId, refresh=$refresh)"
}

/** 模型目录响应；失败时 [manualInput] 为 true，[models] 可能是过期缓存。 */
@Serializable
internal data class ModelCatalogResponseDto(
    val models: List<String> = emptyList(),
    val cached: Boolean = false,
    val stale: Boolean = false,
    val fetchedAtMillis: Long = 0L,
    val manualInput: Boolean = false,
    val code: String? = null,
    val message: String? = null,
)

/**
 * 模型目录接口。
 *
 * 复用配置接口的局域网、同源、会话 Cookie 和限流校验；
 * 请求与响应都不包含 API Key 明文。
 */
internal fun Route.installModelRoutes(controller: TvAgentController, config: TvAgentConfig) {
    post("/api/models") {
        if (!call.authorizeProtectedRequest(controller, config)) {
            return@post
        }
        val request = call.receiveModelCatalogRequest() ?: return@post
        val query = call.resolveModelCatalogQuery(controller, request) ?: return@post
        val result = controller.modelCatalog.listModels(query)
        call.respondJson(HttpStatusCode.OK, result.toDto())
    }
}

private suspend fun ApplicationCall.resolveModelCatalogQuery(
    controller: TvAgentController,
    request: ModelCatalogRequestDto,
): ModelCatalogQuery? {
    val workspaceId = request.workspaceId?.trim()?.takeIf { it.isNotEmpty() }
    if (workspaceId != null && !ModelCatalogProviders.isValidWorkspaceId(workspaceId)) {
        respondApiError(HttpStatusCode.BadRequest, "Workspace ID 格式不正确")
        return null
    }
    val profileId = request.profileId?.trim()?.takeIf { it.isNotEmpty() }
    if (profileId != null) {
        if (profileId.length > LlmProfileValidator.MAX_PROFILE_ID_LENGTH) {
            respondApiError(HttpStatusCode.BadRequest, "档案 ID 过长")
            return null
        }
        val repository = controller.profileRepository
        if (repository == null) {
            respondApiError(HttpStatusCode.ServiceUnavailable, "档案存储未初始化")
            return null
        }
        val profile = repository.listProfiles().firstOrNull { it.id == profileId }
        if (profile == null) {
            respondApiError(HttpStatusCode.NotFound, "配置档案不存在")
            return null
        }
        if (profile.apiKey.isBlank() && !LlmEndpoint.isLocal(profile.endpoint)) {
            respondApiError(HttpStatusCode.BadRequest, "该档案缺少 API Key，请先补充")
            return null
        }
        return ModelCatalogQuery(
            endpoint = profile.endpoint,
            apiKey = profile.apiKey,
            providerId = profile.providerId,
            workspaceId = workspaceId,
            cacheKey = profile.id,
            forceRefresh = request.refresh,
        )
    }

    val endpoint = request.endpoint.trim()
    LlmSettingsValidator.validateEndpoint(endpoint)?.let { error ->
        respondApiError(HttpStatusCode.BadRequest, error)
        return null
    }
    val apiKey = request.apiKey.trim()
    LlmSettingsValidator.validateApiKey(apiKey)?.let { error ->
        respondApiError(HttpStatusCode.BadRequest, error)
        return null
    }
    if (apiKey.isEmpty() && !LlmEndpoint.isLocal(endpoint)) {
        respondApiError(HttpStatusCode.BadRequest, "云端端点必须填写 API Key")
        return null
    }
    val providerId = request.providerId?.trim()?.takeIf { it.isNotEmpty() }
    if (providerId != null && providerId.length > LlmProfileValidator.MAX_PROVIDER_ID_LENGTH) {
        respondApiError(HttpStatusCode.BadRequest, "厂商标识过长")
        return null
    }
    return ModelCatalogQuery(
        endpoint = endpoint,
        apiKey = apiKey,
        providerId = providerId,
        workspaceId = workspaceId,
        cacheKey = null,
        forceRefresh = request.refresh,
    )
}

private suspend fun ApplicationCall.receiveModelCatalogRequest(): ModelCatalogRequestDto? {
    val contentType = request.contentType().withoutParameters()
    if (contentType != ContentType.Application.Json) {
        respondApiError(
            HttpStatusCode.UnsupportedMediaType,
            "请求必须使用 application/json",
        )
        return null
    }
    val declaredLength = request.contentLength()
    if (declaredLength != null && declaredLength > MAX_MODELS_BODY_BYTES.toLong()) {
        respondApiError(HttpStatusCode.BadRequest, "请求体过大")
        return null
    }
    val body = runCatching { receiveText() }.getOrElse {
        respondApiError(HttpStatusCode.BadRequest, "读取请求体失败")
        return null
    }
    if (body.length > MAX_MODELS_BODY_BYTES) {
        respondApiError(HttpStatusCode.BadRequest, "请求体过大")
        return null
    }
    return runCatching {
        routeJson.decodeFromString(ModelCatalogRequestDto.serializer(), body)
    }.getOrElse {
        respondApiError(HttpStatusCode.BadRequest, "请求体不是合法 JSON")
        null
    }
}

private fun ModelCatalogResult.toDto(): ModelCatalogResponseDto = ModelCatalogResponseDto(
    models = models,
    cached = cached,
    stale = stale,
    fetchedAtMillis = fetchedAtMillis,
    manualInput = manualInput,
    code = errorCode?.name,
    message = message,
)
