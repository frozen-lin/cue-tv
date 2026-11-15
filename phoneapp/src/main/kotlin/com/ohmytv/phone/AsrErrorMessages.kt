package com.ohmytv.phone

/**
 * 把服务端返回的 ASR 结构化错误码映射为可展示的中文提示。
 *
 * 手机壳只拿到 HTTP 错误码与 `code` 字段，直接展示「识别失败」无法定位是密钥、
 * 网络还是额度问题。这里按服务端 `AsrErrorCode.toHttpStatus()` 的取值逐条翻译，
 * 并保留原始 `code` 便于对照 TV 端日志。
 */
object AsrErrorMessages {

    fun describe(code: String?, message: String?, rawCode: String? = null): String {
        val base = when (code) {
            "ASR_NOT_CONFIGURED" -> "未配置语音识别，请在网页端填写腾讯云密钥"
            "ASR_UNSUPPORTED_PROVIDER" -> "暂不支持该语音识别服务"
            "ASR_INVALID_ARGUMENT" -> "识别请求参数无效"
            "ASR_UNAUTHORIZED" -> "语音识别鉴权失败，请检查腾讯云密钥"
            "ASR_RATE_LIMITED" -> "识别请求过于频繁，请稍后再试"
            "ASR_TIMEOUT" -> "识别超时，请稍后再试"
            "ASR_NETWORK", "ASR_SERVER_ERROR", "ASR_BAD_RESPONSE" -> "识别服务暂时不可用，请稍后再试"
            "ASR_TOO_LARGE" -> "录音过长，请简短说话"
            "ASR_MISSING_AUDIO", "ASR_READ_FAILED", "ASR_MULTIPLE_PARTS",
            "ASR_UNSUPPORTED_MEDIA_TYPE", -> "录音上传失败，请稍后再试"
            else -> message?.takeIf { it.isNotBlank() } ?: "识别失败"
        }
        val rawSuffix = rawCode?.takeIf { it.isNotBlank() }?.let { "（$it）" } ?: ""
        return if (code.isNullOrBlank()) base + rawSuffix else "$base（$code）$rawSuffix"
    }
}
