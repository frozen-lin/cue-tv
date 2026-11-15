package com.ohmytv.core.asr

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.SocketTimeoutException
import java.net.URI
import java.util.Base64
import java.util.logging.Level
import java.util.logging.Logger

/**
 * 腾讯云一句话识别客户端。
 *
 * - 音频以 PCM 16kHz 16bit 单声道通过 Data/DataLen 字段一次性提交。
 * - 每次调用前从 [credentials] 重新读取配置，确保网页端修改密钥后立即生效。
 * - 日志只记录状态码、耗时、错误码和 RequestId，绝不记录 SecretId / SecretKey、
 *   请求体或上游响应原文。
 */
class TencentAsrClient(
    private val credentials: () -> AsrConfig?,
    private val endpoint: String = DEFAULT_ENDPOINT,
    private val scheme: String = DEFAULT_SCHEME,
    private val region: String = DEFAULT_REGION,
    private val engineModel: String = DEFAULT_ENGINE_MODEL,
    private val voiceFormat: String = DEFAULT_VOICE_FORMAT,
    private val timestampProvider: () -> Long = { System.currentTimeMillis() / 1_000L },
    private val transport: AsrHttpTransport = HttpURLConnectionAsrTransport(),
    private val logger: Logger = Logger.getLogger(TencentAsrClient::class.java.name),
) : AsrClient {

    init {
        require(scheme == "http" || scheme == "https") { "endpoint scheme 必须为 http 或 https" }
        require(endpoint.isNotBlank()) { "endpoint 不能为空" }
        require(region.isNotBlank()) { "region 不能为空" }
        require(engineModel.isNotBlank()) { "engineModel 不能为空" }
        require(voiceFormat.isNotBlank()) { "voiceFormat 不能为空" }
    }

    override suspend fun recognize(request: AsrRequest): AsrResult {
        val config = requireConfigured()
        if (!config.provider.equals(AsrConfig.DEFAULT_PROVIDER, ignoreCase = true)) {
            throw AsrException(
                AsrErrorCode.UNSUPPORTED_PROVIDER,
                "暂不支持的语音识别服务：${config.provider}",
            )
        }

        val startedAt = System.nanoTime()
        val payload = buildRequestBody(request.audio)
        val url = "$scheme://$endpoint/"
        val timestamp = timestampProvider()
        val authorization = Tc3HmacSha256Signer.authorization(
            secretId = config.secretId.trim(),
            secretKey = config.secretKey.trim(),
            service = SERVICE,
            timestampSeconds = timestamp,
            contentType = CONTENT_TYPE,
            host = canonicalHost(url),
            payload = payload,
        )
        val headers = mapOf(
            "Content-Type" to CONTENT_TYPE,
            "Authorization" to authorization,
            "X-TC-Action" to ACTION,
            "X-TC-Timestamp" to timestamp.toString(),
            "X-TC-Version" to API_VERSION,
            "X-TC-Region" to region,
        )

        try {
            val response = transport.post(url, headers, payload)
            val elapsedMs = elapsedMillis(startedAt)
            val parsed = parseResponse(response.body.toString(Charsets.UTF_8))
            val body = parsed?.response
            // 先看腾讯云结构化错误码，再退回 HTTP 状态码；两者都缺失才算响应不可解析。
            if (body?.error != null) {
                val rawCode = body.error.code
                val code = mapError(rawCode, response.statusCode)
                logFailure(response.statusCode, elapsedMs, code, body.requestId, rawCode)
                throw AsrException(code, describe(code), rawCode = rawCode)
            }
            if (response.statusCode !in 200..299) {
                val code = mapStatus(response.statusCode)
                logFailure(response.statusCode, elapsedMs, code, body?.requestId)
                throw AsrException(code, describe(code))
            }
            if (body == null) {
                logFailure(response.statusCode, elapsedMs, AsrErrorCode.BAD_RESPONSE, null)
                throw AsrException(AsrErrorCode.BAD_RESPONSE, describe(AsrErrorCode.BAD_RESPONSE))
            }
            logSuccess(response.statusCode, elapsedMs, body.audioDuration)
            return AsrResult(body.result.orEmpty())
        } catch (error: CancellationException) {
            throw error
        } catch (error: AsrException) {
            throw error
        } catch (error: SocketTimeoutException) {
            logFailure(-1, elapsedMillis(startedAt), AsrErrorCode.TIMEOUT, null)
            throw AsrException(AsrErrorCode.TIMEOUT, describe(AsrErrorCode.TIMEOUT), error)
        } catch (error: Exception) {
            logFailure(-1, elapsedMillis(startedAt), AsrErrorCode.NETWORK, null)
            throw AsrException(AsrErrorCode.NETWORK, describe(AsrErrorCode.NETWORK), error)
        }
    }

    private fun requireConfigured(): AsrConfig {
        val config = credentials()
        if (config == null || !config.isConfigured()) {
            throw AsrException(AsrErrorCode.NOT_CONFIGURED, describe(AsrErrorCode.NOT_CONFIGURED))
        }
        return config
    }

    private fun buildRequestBody(audio: ByteArray): ByteArray {
        val request = SentenceRecognitionRequest(
            engServiceType = engineModel,
            sourceType = SOURCE_TYPE_DATA,
            voiceFormat = voiceFormat,
            data = Base64.getEncoder().encodeToString(audio),
            dataLen = audio.size.toLong(),
        )
        return JSON.encodeToString(SentenceRecognitionRequest.serializer(), request)
            .toByteArray(Charsets.UTF_8)
    }

    private fun parseResponse(raw: String): Envelope? = runCatching {
        JSON.decodeFromString(Envelope.serializer(), raw)
    }.getOrNull()

    private fun canonicalHost(url: String): String {
        val uri = URI(url)
        return if (uri.port == -1) uri.host else "${uri.host}:${uri.port}"
    }

    private fun mapError(code: String?, statusCode: Int): AsrErrorCode = when {
        code == null -> mapStatus(statusCode)
        code.startsWith("AuthFailure") ||
            code.startsWith("UnauthorizedOperation") -> AsrErrorCode.UNAUTHORIZED
        code.startsWith("InvalidParameter") ||
            code.startsWith("InvalidParameterValue") -> AsrErrorCode.INVALID_ARGUMENT
        code.startsWith("LimitExceeded") ||
            code.startsWith("RequestLimitExceeded") ||
            code.contains("TooManyRequests") -> AsrErrorCode.RATE_LIMITED
        else -> AsrErrorCode.SERVER_ERROR
    }

    private fun mapStatus(statusCode: Int): AsrErrorCode = when (statusCode) {
        in 400..499 -> when (statusCode) {
            401, 403 -> AsrErrorCode.UNAUTHORIZED
            429 -> AsrErrorCode.RATE_LIMITED
            else -> AsrErrorCode.INVALID_ARGUMENT
        }
        else -> AsrErrorCode.SERVER_ERROR
    }

    private fun describe(code: AsrErrorCode): String = when (code) {
        AsrErrorCode.NOT_CONFIGURED -> "未配置语音识别，请在网页端填写腾讯云密钥"
        AsrErrorCode.UNSUPPORTED_PROVIDER -> "暂不支持的语音识别服务"
        AsrErrorCode.INVALID_ARGUMENT -> "音频参数不被语音识别服务接受"
        AsrErrorCode.UNAUTHORIZED -> "语音识别服务认证失败"
        AsrErrorCode.RATE_LIMITED -> "语音识别请求过于频繁或额度已用尽"
        AsrErrorCode.TIMEOUT -> "语音识别请求超时"
        AsrErrorCode.NETWORK -> "无法连接语音识别服务"
        AsrErrorCode.BAD_RESPONSE -> "语音识别服务返回无法解析的响应"
        AsrErrorCode.SERVER_ERROR -> "语音识别服务调用失败"
    }

    private fun logSuccess(status: Int, elapsedMs: Long, audioDurationMs: Long?) {
        logger.info(
            "ASR 请求完成：状态=$status，耗时=${elapsedMs}ms，" +
                "音频时长=${audioDurationMs ?: "未知"}ms",
        )
    }

    private fun logFailure(
        status: Int,
        elapsedMs: Long,
        code: AsrErrorCode,
        requestId: String?,
        rawCode: String? = null,
    ) {
        logger.log(
            Level.WARNING,
            "ASR 请求失败：状态=$status，耗时=${elapsedMs}ms，错误码=$code，" +
                "上游错误码=${rawCode ?: "无"}，RequestId=${requestId ?: "无"}",
        )
    }

    private fun elapsedMillis(startedAt: Long): Long =
        (System.nanoTime() - startedAt) / 1_000_000L

    /** 官方请求体；字段名与顺序固定，签名对请求体哈希敏感。 */
    @Serializable
    private data class SentenceRecognitionRequest(
        @SerialName("EngSerViceType") val engServiceType: String,
        @SerialName("SourceType") val sourceType: Int,
        @SerialName("VoiceFormat") val voiceFormat: String,
        @SerialName("Data") val data: String,
        @SerialName("DataLen") val dataLen: Long,
    )

    /** 腾讯云统一响应外壳。 */
    @Serializable
    private data class Envelope(
        @SerialName("Response") val response: ResponsePayload? = null,
    )

    @Serializable
    private data class ResponsePayload(
        @SerialName("Result") val result: String? = null,
        @SerialName("AudioDuration") val audioDuration: Long? = null,
        @SerialName("RequestId") val requestId: String? = null,
        @SerialName("Error") val error: ApiError? = null,
    )

    @Serializable
    private data class ApiError(
        @SerialName("Code") val code: String? = null,
        @SerialName("Message") val message: String? = null,
    )

    companion object {
        const val DEFAULT_ENDPOINT: String = "asr.tencentcloudapi.com"
        const val DEFAULT_SCHEME: String = "https"
        const val DEFAULT_REGION: String = "ap-guangzhou"
        const val DEFAULT_ENGINE_MODEL: String = "16k_zh"
        const val DEFAULT_VOICE_FORMAT: String = "pcm"

        const val ACTION: String = "SentenceRecognition"
        const val API_VERSION: String = "2019-06-14"
        const val SERVICE: String = "asr"
        const val CONTENT_TYPE: String = "application/json; charset=utf-8"

        /** SourceType=1 表示音频数据放在请求体中。 */
        private const val SOURCE_TYPE_DATA: Int = 1

        private val JSON: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }
    }
}
