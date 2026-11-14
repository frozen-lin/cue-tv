package com.ohmytv.server.routes

import com.ohmytv.core.asr.AsrConfig
import com.ohmytv.core.asr.AsrSettingsRepository
import com.ohmytv.core.asr.AsrSettingsValidator
import com.ohmytv.server.TvAgentConfig
import com.ohmytv.server.TvAgentController
import com.ohmytv.server.support.authorizeProtectedRequest
import com.ohmytv.server.support.respondApiError
import com.ohmytv.server.support.respondJson
import com.ohmytv.server.support.routeJson
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.request.contentLength
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveChannel
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream

/** ASR 写入请求体上限；密钥本身已有更严格的长度校验。 */
private const val MAX_ASR_BODY_BYTES: Int = 16 * 1024

/** ASR 配置摘要响应，不包含密钥明文。 */
@Serializable
internal data class AsrConfigDto(
    val provider: String,
    val hasSecretId: Boolean = false,
    val hasSecretKey: Boolean = false,
)

/** ASR 写入请求；密钥只写不读，留空表示清除对应字段。 */
@Serializable
internal data class AsrWriteRequest(
    val provider: String = "",
    val secretId: String = "",
    val secretKey: String = "",
) {
    override fun toString(): String =
        "AsrWriteRequest(provider=$provider, secretId=${AsrConfig.maskSecret(secretId)}, " +
            "secretKey=${AsrConfig.maskSecret(secretKey)})"
}

/**
 * 单份语音识别配置接口。
 *
 * 与档案接口一致复用局域网、同源、会话 Cookie 和限流校验。
 * GET 只返回脱敏状态，PUT 写入后由仓库加密落盘。
 */
internal fun Route.installAsrRoutes(controller: TvAgentController, config: TvAgentConfig) {
    get("/api/asr") {
        if (!call.authorizeProtectedRequest(controller, config)) {
            return@get
        }
        val repository = call.asrRepositoryOrRespond(controller) ?: return@get
        val asrConfig = call.readAsrConfigOrRespond(repository) ?: return@get
        call.respondJson(HttpStatusCode.OK, asrConfig.toDto())
    }

    put("/api/asr") {
        if (!call.authorizeProtectedRequest(controller, config)) {
            return@put
        }
        val repository = call.asrRepositoryOrRespond(controller) ?: return@put
        val request = call.receiveAsrRequest() ?: return@put
        val validationError = AsrSettingsValidator.validate(
            request.provider,
            request.secretId,
            request.secretKey,
        )
        if (validationError != null) {
            call.respondApiError(HttpStatusCode.BadRequest, validationError)
            return@put
        }
        val saved = call.saveAsrConfigOrRespond(repository, request.toConfig()) ?: return@put
        call.respondJson(HttpStatusCode.OK, saved.toDto())
    }
}

private fun AsrConfig.toDto(): AsrConfigDto = AsrConfigDto(
    provider = AsrSettingsValidator.normalizeProvider(provider),
    hasSecretId = hasSecretId(),
    hasSecretKey = hasSecretKey(),
)

private fun AsrWriteRequest.toConfig(): AsrConfig = AsrConfig(
    provider = AsrSettingsValidator.normalizeProvider(provider),
    secretId = secretId.trim(),
    secretKey = secretKey.trim(),
)

private suspend fun ApplicationCall.asrRepositoryOrRespond(
    controller: TvAgentController,
): AsrSettingsRepository? {
    val repository = controller.asrSettingsRepository
    if (repository == null) {
        respondApiError(HttpStatusCode.ServiceUnavailable, "语音识别存储未初始化")
        return null
    }
    return repository
}

private suspend fun ApplicationCall.readAsrConfigOrRespond(
    repository: AsrSettingsRepository,
): AsrConfig? = try {
    repository.loadAsrConfig() ?: AsrConfig()
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    respondApiError(HttpStatusCode.InternalServerError, "语音识别配置读取失败，请重试")
    null
}

private suspend fun ApplicationCall.saveAsrConfigOrRespond(
    repository: AsrSettingsRepository,
    config: AsrConfig,
): AsrConfig? = try {
    repository.saveAsrConfig(config)
    config
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    respondApiError(HttpStatusCode.InternalServerError, "语音识别配置保存失败，请重试")
    null
}

private suspend fun ApplicationCall.receiveAsrRequest(): AsrWriteRequest? {
    val contentType = request.contentType().withoutParameters()
    if (contentType != ContentType.Application.Json) {
        respondApiError(
            HttpStatusCode.UnsupportedMediaType,
            "请求必须使用 application/json",
        )
        return null
    }
    val declaredLength = request.contentLength()
    if (declaredLength != null && declaredLength > MAX_ASR_BODY_BYTES.toLong()) {
        respondApiError(HttpStatusCode.BadRequest, "请求体过大")
        return null
    }
    // 按字节流读取并强制上限，chunked 请求也不能绕过限制。
    val body = try {
        receiveLimitedText(MAX_ASR_BODY_BYTES)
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
        routeJson.decodeFromString(AsrWriteRequest.serializer(), body)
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
