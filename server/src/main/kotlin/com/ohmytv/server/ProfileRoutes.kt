package com.ohmytv.server

import com.ohmytv.core.settings.LlmProfile
import com.ohmytv.core.settings.LlmProfileResolver
import com.ohmytv.core.settings.LlmProfileSummary
import com.ohmytv.core.settings.LlmProfileValidationException
import com.ohmytv.core.settings.LlmSettings
import com.ohmytv.core.settings.ProfileRepository
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.request.contentLength
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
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
        if (!call.applyActiveProfileOrRespond(controller, repository)) {
            return@post
        }
        call.respondProfileList(repository)
    }

    put("/api/profiles/{id}") {
        if (!call.authorizeConfigRequest(controller, config)) {
            return@put
        }
        val repository = call.profileRepositoryOrRespond(controller) ?: return@put
        val id = call.parameters["id"].orEmpty()
        val profiles = call.readProfilesOrRespond(repository) ?: return@put
        val existing = profiles.firstOrNull { it.id == id }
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
        if (!call.applyActiveProfileOrRespond(controller, repository)) {
            return@put
        }
        call.respondProfileList(repository)
    }

    post("/api/profiles/{id}/activate") {
        if (!call.authorizeConfigRequest(controller, config)) {
            return@post
        }
        val repository = call.profileRepositoryOrRespond(controller) ?: return@post
        val id = call.parameters["id"].orEmpty()
        val activated = call.activateOrRespond(repository, id) ?: return@post
        if (!activated) {
            call.respondApiError(HttpStatusCode.NotFound, "档案不存在")
            return@post
        }
        if (!call.applyActiveProfileOrRespond(controller, repository)) {
            return@post
        }
        call.respondProfileList(repository)
    }

    delete("/api/profiles/{id}") {
        if (!call.authorizeConfigRequest(controller, config)) {
            return@delete
        }
        val repository = call.profileRepositoryOrRespond(controller) ?: return@delete
        val id = call.parameters["id"].orEmpty()
        val deleted = call.deleteOrRespond(repository, id) ?: return@delete
        if (!deleted) {
            call.respondApiError(HttpStatusCode.NotFound, "档案不存在")
            return@delete
        }
        if (!call.applyActiveProfileOrRespond(controller, repository)) {
            return@delete
        }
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

/**
 * 读取全部档案。
 *
 * 返回 null 表示已经响应了明确错误；空列表是合法结果。
 */
private suspend fun ApplicationCall.readProfilesOrRespond(
    repository: ProfileRepository,
): List<LlmProfile>? = try {
    repository.listProfiles()
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    respondApiError(HttpStatusCode.InternalServerError, "档案读取失败，请重试")
    null
}

/** 保存档案；校验失败返回 400，其他异常返回不泄露细节的 500。 */
private suspend fun ApplicationCall.saveProfileOrRespond(
    repository: ProfileRepository,
    profile: LlmProfile,
): Boolean = try {
    repository.saveProfile(profile)
    true
} catch (error: CancellationException) {
    throw error
} catch (error: LlmProfileValidationException) {
    respondApiError(HttpStatusCode.BadRequest, error.message ?: "档案不合法")
    false
} catch (error: Exception) {
    respondApiError(HttpStatusCode.InternalServerError, "档案保存失败，请重试")
    false
}

/** 切换生效档案；返回 null 表示已经响应了明确错误。 */
private suspend fun ApplicationCall.activateOrRespond(
    repository: ProfileRepository,
    id: String,
): Boolean? = try {
    repository.activateProfile(id)
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    respondApiError(HttpStatusCode.InternalServerError, "档案切换失败，请重试")
    null
}

/** 删除档案；返回 null 表示已经响应了明确错误。 */
private suspend fun ApplicationCall.deleteOrRespond(
    repository: ProfileRepository,
    id: String,
): Boolean? = try {
    repository.deleteProfile(id)
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    respondApiError(HttpStatusCode.InternalServerError, "档案删除失败，请重试")
    null
}

/** 以仓库中的生效档案为准，确保删除或切换后 Agent 立即使用新配置。 */
private suspend fun ApplicationCall.applyActiveProfileOrRespond(
    controller: TvAgentController,
    repository: ProfileRepository,
): Boolean {
    val settings = try {
        repository.activeProfile()?.toLlmSettings()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        respondApiError(
            HttpStatusCode.InternalServerError,
            "档案已保存，但生效配置读取失败，请重试",
        )
        return false
    }
    controller.applyLlmSettings(settings)
    return true
}

private suspend fun ApplicationCall.respondProfileList(repository: ProfileRepository) {
    val summaries = try {
        repository.listSummaries()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        respondApiError(HttpStatusCode.InternalServerError, "档案读取失败，请重试")
        return
    }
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
    // 按字节流读取并强制上限，chunked 请求也不能绕过限制。
    val body = try {
        receiveLimitedText(MAX_PROFILE_BODY_BYTES)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        respondApiError(HttpStatusCode.BadRequest, "读取请求体失败")
        return null
    }
    if (body == null) {
        respondApiError(HttpStatusCode.BadRequest, "请求体过大")
        return null
    }
    return runCatching {
        profileJson.decodeFromString(ProfileWriteRequest.serializer(), body)
    }.getOrElse { error ->
        if (error is CancellationException) {
            throw error
        }
        respondApiError(HttpStatusCode.BadRequest, "请求体不是合法 JSON")
        null
    }
}

/** 读取请求体并强制字节上限；超过上限时返回 null。 */
private suspend fun ApplicationCall.receiveLimitedText(maxBytes: Int): String? {
    val channel = receiveChannel()
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (true) {
        val read = channel.readAvailable(buffer)
        if (read == -1) {
            break
        }
        if (read == 0) {
            continue
        }
        if (output.size() + read > maxBytes) {
            return null
        }
        output.write(buffer, 0, read)
    }
    return output.toString(Charsets.UTF_8.name())
}

private suspend inline fun <reified T> ApplicationCall.respondJson(
    status: HttpStatusCode,
    value: T,
) {
    response.headers.append(HttpHeaders.CacheControl, "no-store")
    response.headers.append("X-Content-Type-Options", "nosniff")
    respondText(
        text = profileJson.encodeToString(value),
        contentType = ContentType.Application.Json.withCharset(Charsets.UTF_8),
        status = status,
    )
}
