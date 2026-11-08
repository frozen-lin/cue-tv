package com.ohmytv.server

import com.ohmytv.core.settings.LlmProfile
import com.ohmytv.core.settings.LlmProfileResolver
import com.ohmytv.core.settings.LlmProfileSummary
import com.ohmytv.core.settings.LlmProfileValidationException
import com.ohmytv.core.settings.LlmSettings
import com.ohmytv.core.settings.ProfileRepository
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.request.contentLength
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

private val profileJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** 档案写入请求体上限；Key 与端点本身已有更严格的长度校验。 */
private const val MAX_PROFILE_BODY_BYTES: Int = 16 * 1024

/** 档案写入请求；apiKey 为空时按主机规则沿用已保存的 Key。 */
@Serializable
internal data class ProfileWriteRequest(
    val name: String = "",
    val providerId: String? = null,
    val endpoint: String = "",
    val apiKey: String = "",
    val model: String = "",
) {
    override fun toString(): String =
        "ProfileWriteRequest(name=$name, providerId=$providerId, endpoint=$endpoint, " +
            "apiKey=${LlmSettings.maskApiKey(apiKey)}, model=$model)"
}

/** 档案摘要响应，不包含 API Key 明文。 */
@Serializable
internal data class ProfileSummaryDto(
    val id: String,
    val name: String,
    val providerId: String? = null,
    val endpoint: String,
    val model: String,
    val maskedApiKey: String? = null,
    val hasApiKey: Boolean = false,
    val active: Boolean = false,
    val configured: Boolean = false,
)

/** 档案列表响应；activeProfileId 为空表示未配置。 */
@Serializable
internal data class ProfileListResponse(
    val profiles: List<ProfileSummaryDto> = emptyList(),
    val activeProfileId: String? = null,
)

/**
 * 多配置档案接口。
 *
 * 所有接口复用配置接口的局域网、同源、会话 Cookie 和限流校验。
 * 创建、更新、激活或删除后会立即重建 Agent 的 LLM 客户端。
 */
internal fun Route.installProfileRoutes(controller: TvAgentController, config: TvAgentConfig) {
    get("/api/profiles") {
        if (!call.authorizeConfigRequest(controller, config)) {
            return@get
        }
        val repository = call.profileRepositoryOrRespond(controller) ?: return@get
        call.respondProfileList(repository)
    }

    post("/api/profiles") {
        if (!call.authorizeConfigRequest(controller, config)) {
            return@post
        }
        val repository = call.profileRepositoryOrRespond(controller) ?: return@post
        val request = call.receiveProfileRequest() ?: return@post
        // 新档案由服务端生成 ID，避免客户端伪造或覆盖已有档案。
        val requested = request.toProfile(id = UUID.randomUUID().toString())
        val resolved = LlmProfileResolver.resolve(requested, existing = null)
        val validationError = resolved.validationError()
        if (validationError != null) {
            call.respondApiError(HttpStatusCode.BadRequest, validationError)
            return@post
        }
        if (!call.saveProfileOrRespond(repository, resolved.profile)) {
            return@post
        }
        controller.applyActiveProfile(repository)
        call.respondProfileList(repository)
    }

    put("/api/profiles/{id}") {
        if (!call.authorizeConfigRequest(controller, config)) {
            return@put
        }
        val repository = call.profileRepositoryOrRespond(controller) ?: return@put
        val id = call.parameters["id"].orEmpty()
        val existing = repository.listProfiles().firstOrNull { it.id == id }
        if (existing == null) {
            call.respondApiError(HttpStatusCode.NotFound, "档案不存在")
            return@put
        }
        val request = call.receiveProfileRequest() ?: return@put
        val resolved = LlmProfileResolver.resolve(request.toProfile(id = id), existing)
        val validationError = resolved.validationError()
        if (validationError != null) {
            call.respondApiError(HttpStatusCode.BadRequest, validationError)
            return@put
        }
        if (!call.saveProfileOrRespond(repository, resolved.profile)) {
            return@put
        }
        controller.applyActiveProfile(repository)
        call.respondProfileList(repository)
    }

    post("/api/profiles/{id}/activate") {
        if (!call.authorizeConfigRequest(controller, config)) {
            return@post
        }
        val repository = call.profileRepositoryOrRespond(controller) ?: return@post
        val id = call.parameters["id"].orEmpty()
        if (!repository.activateProfile(id)) {
            call.respondApiError(HttpStatusCode.NotFound, "档案不存在")
            return@post
        }
        controller.applyActiveProfile(repository)
        call.respondProfileList(repository)
    }

    delete("/api/profiles/{id}") {
        if (!call.authorizeConfigRequest(controller, config)) {
            return@delete
        }
        val repository = call.profileRepositoryOrRespond(controller) ?: return@delete
        val id = call.parameters["id"].orEmpty()
        if (!repository.deleteProfile(id)) {
            call.respondApiError(HttpStatusCode.NotFound, "档案不存在")
            return@delete
        }
        controller.applyActiveProfile(repository)
        call.respondProfileList(repository)
    }
}

private fun ProfileWriteRequest.toProfile(id: String): LlmProfile = LlmProfile(
    id = id,
    name = name,
    providerId = providerId,
    endpoint = endpoint,
    apiKey = apiKey,
    model = model,
)

private fun LlmProfileSummary.toDto(): ProfileSummaryDto = ProfileSummaryDto(
    id = id,
    name = name,
    providerId = providerId,
    endpoint = endpoint,
    model = model,
    maskedApiKey = maskedApiKey,
    hasApiKey = hasApiKey,
    active = active,
    configured = configured,
)

/** 以仓库中的生效档案为准，确保删除或切换后 Agent 立即使用新配置。 */
private fun TvAgentController.applyActiveProfile(repository: ProfileRepository) {
    applyLlmSettings(repository.activeProfile()?.toLlmSettings())
}

private suspend fun ApplicationCall.profileRepositoryOrRespond(
    controller: TvAgentController,
): ProfileRepository? {
    val repository = controller.profileRepository
    if (repository == null) {
        respondApiError(HttpStatusCode.ServiceUnavailable, "档案存储未初始化")
        return null
    }
    return repository
}

/** 保存档案；校验失败返回 400，其他异常返回不泄露细节的 500。 */
private suspend fun ApplicationCall.saveProfileOrRespond(
    repository: ProfileRepository,
    profile: LlmProfile,
): Boolean {
    val saved = runCatching { repository.saveProfile(profile) }
    val error = saved.exceptionOrNull()
    if (error == null) {
        return true
    }
    if (error is LlmProfileValidationException) {
        respondApiError(HttpStatusCode.BadRequest, error.message ?: "档案不合法")
    } else {
        respondApiError(HttpStatusCode.InternalServerError, "档案保存失败，请重试")
    }
    return false
}

private suspend fun ApplicationCall.respondProfileList(repository: ProfileRepository) {
    val summaries = repository.listSummaries()
    respondJson(
        HttpStatusCode.OK,
        ProfileListResponse(
            profiles = summaries.map { it.toDto() },
            activeProfileId = summaries.firstOrNull { it.active }?.id,
        ),
    )
}

private suspend fun ApplicationCall.receiveProfileRequest(): ProfileWriteRequest? {
    val contentType = request.contentType().withoutParameters()
    if (contentType != ContentType.Application.Json) {
        respondApiError(
            HttpStatusCode.UnsupportedMediaType,
            "请求必须使用 application/json",
        )
        return null
    }
    val declaredLength = request.contentLength()
    if (declaredLength != null && declaredLength > MAX_PROFILE_BODY_BYTES.toLong()) {
        respondApiError(HttpStatusCode.BadRequest, "请求体过大")
        return null
    }
    val body = runCatching { receiveText() }.getOrElse {
        respondApiError(HttpStatusCode.BadRequest, "读取请求体失败")
        return null
    }
    if (body.length > MAX_PROFILE_BODY_BYTES) {
        respondApiError(HttpStatusCode.BadRequest, "请求体过大")
        return null
    }
    return runCatching {
        profileJson.decodeFromString(ProfileWriteRequest.serializer(), body)
    }.getOrElse {
        respondApiError(HttpStatusCode.BadRequest, "请求体不是合法 JSON")
        null
    }
}

private suspend inline fun <reified T> ApplicationCall.respondJson(
    status: HttpStatusCode,
    value: T,
) {
    response.headers.append(io.ktor.http.HttpHeaders.CacheControl, "no-store")
    response.headers.append("X-Content-Type-Options", "nosniff")
    respondText(
        text = profileJson.encodeToString(value),
        contentType = ContentType.Application.Json.withCharset(Charsets.UTF_8),
        status = status,
    )
}
