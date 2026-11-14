package com.ohmytv.server.routes

import com.ohmytv.core.asr.AsrClient
import com.ohmytv.core.asr.AsrConfig
import com.ohmytv.core.asr.AsrErrorCode
import com.ohmytv.core.asr.AsrException
import com.ohmytv.core.asr.AsrRequest
import com.ohmytv.core.asr.AsrResult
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
import io.ktor.http.content.PartData
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.request.contentLength
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.receiveMultipart
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import io.ktor.server.routing.post
import io.ktor.utils.io.core.Input
import io.ktor.utils.io.core.readAvailable
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream

/** ASR 写入请求体上限；密钥本身已有更严格的长度校验。 */
private const val MAX_ASR_BODY_BYTES: Int = 16 * 1024

/** PCM 16kHz 16bit 单声道 30 秒对应的字节数，即音频时长上限。 */
private const val MAX_ASR_AUDIO_BYTES: Int = 960_000

/** multipart 请求整体上限；给边界与表单头留出余量，避免大文件打满内存。 */
private const val MAX_ASR_REQUEST_BYTES: Int = 1_200_000

/** ASR 配置摘要响应，不包含密钥明文。 */
@Serializable
internal data class AsrConfigDto(
    val provider: String,
    val hasSecretId: Boolean = false,
    val hasSecretKey: Boolean = false,
)

/** 识别响应；只包含文字，不含密钥或上游细节。 */
@Serializable
internal data class AsrRecognizeResponseDto(val text: String)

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

    post("/api/asr") {
        if (!call.authorizeProtectedRequest(controller, config)) {
            return@post
        }
        val client = call.asrClientOrRespond(controller) ?: return@post
        val declaredLength = call.request.contentLength()
        if (declaredLength != null && declaredLength > MAX_ASR_REQUEST_BYTES.toLong()) {
            call.respondApiError(
                HttpStatusCode.PayloadTooLarge,
                "请求体过大",
                code = "ASR_TOO_LARGE",
            )
            return@post
        }
        val audio = call.receiveAsrAudio() ?: return@post
        val result = call.recognizeOrRespond(client, audio) ?: return@post
        call.respondJson(HttpStatusCode.OK, AsrRecognizeResponseDto(result.text))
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

private suspend fun ApplicationCall.asrClientOrRespond(controller: TvAgentController): AsrClient? {
    val client = controller.asrClient
    if (client == null) {
        respondApiError(
            HttpStatusCode.ServiceUnavailable,
            "语音识别未配置，请在网页端填写腾讯云密钥",
            code = "ASR_NOT_CONFIGURED",
        )
    }
    return client
}

/**
 * 读取 multipart 中的音频分片并强制请求体与时长上限。
 *
 * 只接受一个 FileItem / BinaryItem；超限、缺少或读取失败都返回结构化错误。
 */
private suspend fun ApplicationCall.receiveAsrAudio(): ByteArray? {
    val contentType = request.contentType().withoutParameters()
    if (contentType != ContentType.MultiPart.FormData) {
        respondApiError(
            HttpStatusCode.UnsupportedMediaType,
            "请求必须使用 multipart/form-data",
            code = "ASR_UNSUPPORTED_MEDIA_TYPE",
        )
        return null
    }
    val multipart = try {
        receiveMultipart()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        respondApiError(HttpStatusCode.BadRequest, "读取音频失败", code = "ASR_READ_FAILED")
        return null
    }

    var audio: ByteArray? = null
    while (true) {
        val part = try {
            multipart.readPart()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            respondApiError(HttpStatusCode.BadRequest, "读取音频失败", code = "ASR_READ_FAILED")
            return null
        } ?: break

        val partBytes = try {
            when (part) {
                is PartData.FileItem -> part.provider().use { readBoundedBytes(it, MAX_ASR_REQUEST_BYTES) }
                is PartData.BinaryItem -> part.provider().use { readBoundedBytes(it, MAX_ASR_REQUEST_BYTES) }
                else -> PartAudio.Ignored
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            respondApiError(HttpStatusCode.BadRequest, "读取音频失败", code = "ASR_READ_FAILED")
            return null
        } finally {
            part.dispose()
        }

        when (partBytes) {
            is PartAudio.TooLarge -> {
                respondApiError(HttpStatusCode.PayloadTooLarge, "请求体过大", code = "ASR_TOO_LARGE")
                return null
            }
            PartAudio.Ignored -> continue
            is PartAudio.Content -> {
                if (audio != null) {
                    respondApiError(
                        HttpStatusCode.BadRequest,
                        "请求包含多个音频分片",
                        code = "ASR_MULTIPLE_PARTS",
                    )
                    return null
                }
                if (partBytes.bytes.size > MAX_ASR_AUDIO_BYTES) {
                    respondApiError(
                        HttpStatusCode.PayloadTooLarge,
                        "音频超过 30 秒上限",
                        code = "ASR_TOO_LARGE",
                    )
                    return null
                }
                audio = partBytes.bytes
            }
        }
    }

    if (audio == null || audio.isEmpty()) {
        respondApiError(HttpStatusCode.BadRequest, "请求缺少音频分片", code = "ASR_MISSING_AUDIO")
        return null
    }
    return audio
}

/** multipart 分片读取结果；超限与可忽略分片分开表达。 */
private sealed interface PartAudio {
    data class Content(val bytes: ByteArray) : PartAudio

    data object TooLarge : PartAudio

    data object Ignored : PartAudio
}

/**
 * 读取分片并强制字节上限。
 *
 * 超过 [maxBytes] 时返回 [PartAudio.TooLarge]，避免 chunked 请求绕过 Content-Length 检查打满内存。
 */
private fun readBoundedBytes(input: Input, maxBytes: Int): PartAudio {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (true) {
        // Input.readAvailable 在读完时返回 0 而不是 -1，必须把它当作结束，否则会空转。
        val read = input.readAvailable(buffer)
        if (read <= 0) {
            break
        }
        if (output.size() + read > maxBytes) {
            return PartAudio.TooLarge
        }
        output.write(buffer, 0, read)
    }
    return PartAudio.Content(output.toByteArray())
}

private suspend fun ApplicationCall.recognizeOrRespond(
    client: AsrClient,
    audio: ByteArray,
): AsrResult? = try {
    client.recognize(AsrRequest(audio))
} catch (error: CancellationException) {
    throw error
} catch (error: AsrException) {
    val (status, code) = error.errorCode.toHttpStatus()
    respondApiError(status, error.message ?: "语音识别失败", code = code)
    null
} catch (error: Exception) {
    respondApiError(HttpStatusCode.BadGateway, "语音识别调用失败", code = "ASR_NETWORK")
    null
}

private fun AsrErrorCode.toHttpStatus(): Pair<HttpStatusCode, String> = when (this) {
    AsrErrorCode.NOT_CONFIGURED -> HttpStatusCode.ServiceUnavailable to "ASR_NOT_CONFIGURED"
    AsrErrorCode.UNSUPPORTED_PROVIDER -> HttpStatusCode.ServiceUnavailable to "ASR_UNSUPPORTED_PROVIDER"
    AsrErrorCode.INVALID_ARGUMENT -> HttpStatusCode.BadRequest to "ASR_INVALID_ARGUMENT"
    AsrErrorCode.UNAUTHORIZED -> HttpStatusCode.BadGateway to "ASR_UNAUTHORIZED"
    AsrErrorCode.RATE_LIMITED -> HttpStatusCode.TooManyRequests to "ASR_RATE_LIMITED"
    AsrErrorCode.TIMEOUT -> HttpStatusCode.GatewayTimeout to "ASR_TIMEOUT"
    AsrErrorCode.NETWORK -> HttpStatusCode.BadGateway to "ASR_NETWORK"
    AsrErrorCode.BAD_RESPONSE -> HttpStatusCode.BadGateway to "ASR_BAD_RESPONSE"
    AsrErrorCode.SERVER_ERROR -> HttpStatusCode.BadGateway to "ASR_SERVER_ERROR"
}
