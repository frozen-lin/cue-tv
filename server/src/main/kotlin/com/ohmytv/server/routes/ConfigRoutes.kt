package com.ohmytv.server.routes
import com.ohmytv.server.TvAgentConfig
import com.ohmytv.server.TvAgentController
import com.ohmytv.server.support.authorizeProtectedRequest
import com.ohmytv.server.support.respondApiError
import com.ohmytv.server.support.respondJson
import com.ohmytv.server.support.routeJson

import com.ohmytv.core.settings.LlmProfileValidationException
import com.ohmytv.core.settings.LlmSettings
import com.ohmytv.core.settings.LlmSettingsResolver
import com.ohmytv.core.settings.llmConfigSummary
import com.ohmytv.core.status.AccessibilityEnableResult
import com.ohmytv.core.status.RuntimeStatus
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.request.contentLength
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.serialization.Serializable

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

/** 手机网页使用的运行时自检响应。 */
@Serializable
internal data class RuntimeStatusDto(
    val shizukuState: String? = null,
    val accessibilityEnabled: Boolean = false,
    val keepAliveMode: String? = null,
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

/** 无障碍启用结果。 */
@Serializable
internal data class AccessibilityEnableDto(
    val success: Boolean,
    val method: String? = null,
    val message: String,
)

/**
 * 配置与状态接口。
 *
 * 所有接口都要求已配对会话 Cookie，且只接受局域网来源。
 * 响应和日志中绝不出现 API Key 明文。
 */
internal fun Route.installConfigRoutes(controller: TvAgentController, config: TvAgentConfig) {
    get("/api/config") {
        if (!call.authorizeProtectedRequest(controller, config)) {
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
        if (!call.authorizeProtectedRequest(controller, config)) {
            return@put
        }
        val repository = controller.settingsRepository
        if (repository == null) {
            call.respondApiError(HttpStatusCode.ServiceUnavailable, "配置存储未初始化")
            return@put
        }
        val request = call.receiveUpdateRequest() ?: return@put
        val resolved = LlmSettingsResolver.resolve(
            baseUrl = request.baseUrl,
            apiKey = request.apiKey,
            model = request.model,
            existing = repository.loadLlmSettings(),
        )
        val validationError = resolved.validationError()
        if (validationError != null) {
            call.respondApiError(HttpStatusCode.BadRequest, validationError)
            return@put
        }
        val settings = resolved.requireSettings()
        val saved = runCatching { repository.saveLlmSettings(settings) }
        if (saved.isFailure) {
            val error = saved.exceptionOrNull()
            if (error is LlmProfileValidationException) {
                call.respondApiError(
                    HttpStatusCode.BadRequest,
                    error.message ?: "配置不合法",
                )
            } else {
                call.respondApiError(HttpStatusCode.InternalServerError, "配置保存失败，请重试")
            }
            return@put
        }
        // 以仓库中的生效档案为准，确保留空 Key 时沿用已保存的 Key。
        controller.applyLlmSettings(repository.loadLlmSettings())
        call.respondConfig(controller, repository)
    }

    post("/api/config/test") {
        if (!call.authorizeProtectedRequest(controller, config)) {
            return@post
        }
        val repository = controller.settingsRepository
        if (repository == null) {
            call.respondApiError(HttpStatusCode.ServiceUnavailable, "配置存储未初始化")
            return@post
        }
        val request = call.receiveUpdateRequest() ?: return@post
        val resolved = LlmSettingsResolver.resolve(
            baseUrl = request.baseUrl,
            apiKey = request.apiKey,
            model = request.model,
            existing = repository.loadLlmSettings(),
        )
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
        if (!call.authorizeProtectedRequest(controller, config)) {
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
                keepAliveMode = snapshot.keepAliveMode,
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

    post("/api/accessibility/enable") {
        if (!call.authorizeProtectedRequest(controller, config)) {
            return@post
        }
        val enabler = controller.accessibilityEnabler
        if (enabler == null) {
            call.respondApiError(HttpStatusCode.ServiceUnavailable, "无障碍启用能力未初始化")
            return@post
        }
        when (val result = enabler.enable()) {
            is AccessibilityEnableResult.Success -> call.respondJson(
                HttpStatusCode.OK,
                AccessibilityEnableDto(
                    success = true,
                    method = result.method,
                    message = "无障碍服务已启用",
                ),
            )

            is AccessibilityEnableResult.Failure -> call.respondJson(
                HttpStatusCode.OK,
                AccessibilityEnableDto(success = false, message = result.message),
            )
        }
    }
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
        routeJson.decodeFromString(LlmConfigUpdateRequest.serializer(), body)
    }.getOrElse {
        respondApiError(HttpStatusCode.BadRequest, "请求体不是合法 JSON")
        null
    }
}
