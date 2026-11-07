package com.ohmytv.server

import com.ohmytv.core.session.SessionValidation
import com.ohmytv.core.settings.LlmSettings
import com.ohmytv.core.settings.LlmSettingsValidator
import com.ohmytv.core.settings.llmConfigSummary
import com.ohmytv.core.status.RuntimeStatus
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.request.contentLength
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URI

private val configJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private const val MAX_CONFIG_BODY_BYTES: Int = 8 * 1024

/** 配置摘要响应，不包含 API Key 明文。 */
@Serializable
internal data class LlmConfigDto(
    val baseUrl: String? = null,
    val model: String? = null,
    val maskedApiKey: String? = null,
    val hasApiKey: Boolean = false,
    val configured: Boolean = false,
    val agentAvailable: Boolean = false,
)

/** 配置写入请求；apiKey 为空时保留已保存的 Key。 */
@Serializable
internal data class LlmConfigUpdateRequest(
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "",
) {
    override fun toString(): String =
        "LlmConfigUpdateRequest(baseUrl=$baseUrl, apiKey=${LlmSettings.maskApiKey(apiKey)}, model=$model)"
}

@Serializable
internal data class LlmTestResponse(
    val success: Boolean,
    val code: String? = null,
    val message: String? = null,
)

@Serializable
internal data class ApiError(val error: String)

/** 手机网页使用的运行时自检响应。 */
@Serializable
internal data class RuntimeStatusDto(
    val shizukuState: String? = null,
    val accessibilityEnabled: Boolean = false,
    val targetAppDetected: Boolean = false,
    val targetAppPackageName: String? = null,
    val targetAppVersion: String? = null,
    val targetAppActivePackageName: String? = null,
    val tvIp: String? = null,
    val llmConfigured: Boolean = false,
    val llmMaskedApiKey: String? = null,
    val llmBaseUrl: String? = null,
    val llmModel: String? = null,
    val agentAvailable: Boolean = false,
    val taskState: String = "idle",
    val taskDetail: String? = null,
    val serverRunning: Boolean = false,
    val updatedAtMillis: Long = 0L,
)

/**
 * 配置与状态接口。
 *
 * 所有接口都要求已配对会话 Cookie，且只接受局域网来源。
 * 响应和日志中绝不出现 API Key 明文。
 */
internal fun Route.installConfigRoutes(controller: TvAgentController, config: TvAgentConfig) {
    get("/api/config") {
        if (!call.authorizeConfigRequest(controller, config)) {
            return@get
        }
        val repository = controller.settingsRepository
        if (repository == null) {
            call.respondApiError(HttpStatusCode.ServiceUnavailable, "配置存储未初始化")
            return@get
        }
        call.respondConfig(controller, repository)
    }

    put("/api/config") {
        if (!call.authorizeConfigRequest(controller, config)) {
            return@put
        }
        val repository = controller.settingsRepository
        if (repository == null) {
            call.respondApiError(HttpStatusCode.ServiceUnavailable, "配置存储未初始化")
            return@put
        }
        val request = call.receiveUpdateRequest() ?: return@put
        val resolved = request.resolveSettings(repository.loadLlmSettings())
        val validationError = resolved.validationError()
        if (validationError != null) {
            call.respondApiError(HttpStatusCode.BadRequest, validationError)
            return@put
        }
        val settings = resolved.requireSettings()
        val saved = runCatching { repository.saveLlmSettings(settings) }
        if (saved.isFailure) {
            call.respondApiError(HttpStatusCode.InternalServerError, "配置保存失败，请重试")
            return@put
        }
        controller.applyLlmSettings(settings)
        call.respondConfig(controller, repository)
    }

    post("/api/config/test") {
        if (!call.authorizeConfigRequest(controller, config)) {
            return@post
        }
        val repository = controller.settingsRepository
        if (repository == null) {
            call.respondApiError(HttpStatusCode.ServiceUnavailable, "配置存储未初始化")
            return@post
        }
        val request = call.receiveUpdateRequest() ?: return@post
        val resolved = request.resolveSettings(repository.loadLlmSettings())
        val validationError = resolved.validationError()
        if (validationError != null) {
            call.respondApiError(HttpStatusCode.BadRequest, validationError)
            return@post
        }
        val result = controller.llmConfigTester.test(resolved.requireSettings())
        call.respondJson(
            HttpStatusCode.OK,
            LlmTestResponse(
                success = result.success,
                code = result.code?.name,
                message = result.message,
            ),
        )
    }

    get("/api/status") {
        if (!call.authorizeConfigRequest(controller, config)) {
            return@get
        }
        val repository = controller.settingsRepository
        val summary = repository.llmConfigSummary()
        val snapshot = controller.statusProvider?.snapshot() ?: RuntimeStatus()
        val task = controller.taskStatus.value
        call.respondJson(
            HttpStatusCode.OK,
            RuntimeStatusDto(
                shizukuState = snapshot.shizukuState,
                accessibilityEnabled = snapshot.accessibilityEnabled,
                targetAppDetected = snapshot.targetAppDetected,
                targetAppPackageName = snapshot.targetAppPackageName,
                targetAppVersion = snapshot.targetAppVersion,
                targetAppActivePackageName = snapshot.targetAppActivePackageName,
                tvIp = snapshot.tvIp,
                llmConfigured = summary.configured,
                llmMaskedApiKey = summary.maskedApiKey,
                llmBaseUrl = summary.baseUrl,
                llmModel = summary.model,
                agentAvailable = controller.llmClient != null && controller.deviceGateway != null,
                taskState = task.state,
                taskDetail = task.detail,
                serverRunning = snapshot.serverRunning,
                updatedAtMillis = snapshot.updatedAtMillis,
            ),
        )
    }
}

private suspend fun ApplicationCall.authorizeConfigRequest(
    controller: TvAgentController,
    config: TvAgentConfig,
): Boolean {
    val clientIp = request.local.remoteAddress
    if (!NetworkAccess.isPrivateOrLoopback(clientIp)) {
        respondApiError(HttpStatusCode.Forbidden, "仅允许在局域网内访问")
        return false
    }
    val origin = request.headers[HttpHeaders.Origin]
    if (origin != null && !NetworkAccess.isSameOrigin(origin, config.port)) {
        respondApiError(HttpStatusCode.Forbidden, "来源站点不被允许")
        return false
    }
    val token = request.cookies[config.sessionCookieName]
    val validation = token?.let { controller.validateSession(it) }
    if (validation !is SessionValidation.Valid) {
        respondApiError(HttpStatusCode.Unauthorized, "未认证或会话已过期，请重新扫码")
        return false
    }
    if (!controller.allowConfigRequest(clientIp)) {
        respondApiError(HttpStatusCode.TooManyRequests, "请求过于频繁，请稍后再试")
        return false
    }
    return true
}

private suspend fun ApplicationCall.respondConfig(
    controller: TvAgentController,
    repository: com.ohmytv.core.settings.SettingsRepository,
) {
    val summary = repository.llmConfigSummary()
    respondJson(
        HttpStatusCode.OK,
        LlmConfigDto(
            baseUrl = summary.baseUrl,
            model = summary.model,
            maskedApiKey = summary.maskedApiKey,
            hasApiKey = summary.hasApiKey,
            configured = summary.configured,
            agentAvailable = controller.llmClient != null && controller.deviceGateway != null,
        ),
    )
}

private suspend fun ApplicationCall.receiveUpdateRequest(): LlmConfigUpdateRequest? {
    val contentType = request.contentType().withoutParameters()
    if (contentType != ContentType.Application.Json) {
        respondApiError(
            HttpStatusCode.UnsupportedMediaType,
            "请求必须使用 application/json",
        )
        return null
    }
    val declaredLength = request.contentLength()
    if (declaredLength != null && declaredLength > MAX_CONFIG_BODY_BYTES.toLong()) {
        respondApiError(HttpStatusCode.BadRequest, "请求体过大")
        return null
    }
    val body = runCatching { receiveText() }.getOrElse {
        respondApiError(HttpStatusCode.BadRequest, "读取请求体失败")
        return null
    }
    if (body.length > MAX_CONFIG_BODY_BYTES) {
        respondApiError(HttpStatusCode.BadRequest, "请求体过大")
        return null
    }
    return runCatching {
        configJson.decodeFromString(LlmConfigUpdateRequest.serializer(), body)
    }.getOrElse {
        respondApiError(HttpStatusCode.BadRequest, "请求体不是合法 JSON")
        null
    }
}

/**
 * 校验并补全请求。
 *
 * API Key 留空时只允许沿用同一 scheme/host/port 下已保存的 Key，
 * 防止已认证客户端把旧 Key 带到新的 base_url 主机。
 */
private fun LlmConfigUpdateRequest.resolveSettings(
    existing: LlmSettings?,
): ResolvedSettings {
    val trimmedBaseUrl = baseUrl.trim()
    val trimmedModel = model.trim()
    val requestedKey = apiKey.trim()
    val savedKey = existing?.apiKey?.trim().orEmpty()
    val sameAuthority = existing != null &&
        sameEndpointAuthority(existing.baseUrl, trimmedBaseUrl)
    val resolvedKey = when {
        requestedKey.isNotEmpty() -> requestedKey
        sameAuthority -> savedKey
        else -> ""
    }
    val keyHostMismatch = requestedKey.isEmpty() &&
        savedKey.isNotEmpty() &&
        !sameAuthority
    return ResolvedSettings(
        baseUrl = trimmedBaseUrl,
        apiKey = resolvedKey,
        model = trimmedModel,
        keyHostMismatch = keyHostMismatch,
    )
}

private data class ResolvedSettings(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val keyHostMismatch: Boolean = false,
) {
    fun validationError(): String? = when {
        keyHostMismatch -> "更换 base_url 主机或端口时必须重新填写 API Key"
        else -> LlmSettingsValidator.validate(baseUrl, apiKey, model)
    }

    fun requireSettings(): LlmSettings = LlmSettings(
        baseUrl = baseUrl,
        apiKey = apiKey,
        model = model,
    )
}

/** 比较 scheme、host 和实际端口；路径可以变化。 */
private fun sameEndpointAuthority(first: String, second: String): Boolean {
    val firstAuthority = endpointAuthority(first) ?: return false
    val secondAuthority = endpointAuthority(second) ?: return false
    return firstAuthority == secondAuthority
}

private fun endpointAuthority(url: String): Triple<String, String, Int>? {
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    val host = uri.host?.lowercase() ?: return null
    val port = when {
        uri.port != -1 -> uri.port
        scheme == "https" -> 443
        scheme == "http" -> 80
        else -> -1
    }
    return if (port > 0) Triple(scheme, host, port) else null
}

private suspend fun ApplicationCall.respondApiError(
    status: HttpStatusCode,
    message: String,
) {
    respondJson(status, ApiError(message))
}

private suspend inline fun <reified T> ApplicationCall.respondJson(
    status: HttpStatusCode,
    value: T,
) {
    response.headers.append(HttpHeaders.CacheControl, "no-store")
    response.headers.append("X-Content-Type-Options", "nosniff")
    respondText(
        text = configJson.encodeToString(value),
        contentType = ContentType.Application.Json.withCharset(Charsets.UTF_8),
        status = status,
    )
}
