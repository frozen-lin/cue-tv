package com.ohmytv.core.asr

/**
 * 一段待识别的 PCM 音频。
 *
 * 约定格式为 16kHz、16bit、单声道，与手机录音和腾讯云一句话识别引擎一致。
 */
data class AsrRequest(val audio: ByteArray) {
    init {
        require(audio.isNotEmpty()) { "ASR 音频不能为空" }
    }

    override fun equals(other: Any?): Boolean =
        this === other || (other is AsrRequest && audio.contentEquals(other.audio))

    override fun hashCode(): Int = audio.contentHashCode()

    /** 避免 data class 默认 toString 打印音频内容。 */
    override fun toString(): String = "AsrRequest(bytes=${audio.size})"
}

/** 识别结果；[text] 为空表示没有识别到语音。 */
data class AsrResult(val text: String)

/** ASR 调用失败分类，服务端据此映射为 HTTP 状态码。 */
enum class AsrErrorCode {
    NOT_CONFIGURED,
    UNSUPPORTED_PROVIDER,
    INVALID_ARGUMENT,
    UNAUTHORIZED,
    RATE_LIMITED,
    TIMEOUT,
    NETWORK,
    BAD_RESPONSE,
    SERVER_ERROR,
}

/** ASR 调用异常。消息只包含可对外展示的分类信息，不携带密钥或上游原始响应。 */
class AsrException(
    val errorCode: AsrErrorCode,
    message: String,
    cause: Throwable? = null,
    /** 上游厂商标识（如腾讯云 AuthFailure.SignatureFailure），仅用于排障，不含敏感信息。 */
    val rawCode: String? = null,
) : Exception(message, cause)

/** 语音识别客户端抽象；实现负责把音频转成文字或抛出 [AsrException]。 */
interface AsrClient {
    suspend fun recognize(request: AsrRequest): AsrResult
}
