package com.ohmytv.phone

import android.webkit.CookieManager
import com.ohmytv.core.asr.AsrLimits
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/** ASR 上传结果；失败时保留服务端错误码以便区分「未配置」等场景。 */
sealed interface AsrUploadResult {
    data class Success(val text: String) : AsrUploadResult

    data class Failure(
        val code: String?,
        val message: String,
        /** 上游厂商标识（如 AuthFailure.SignatureFailure），用于排障。 */
        val rawCode: String? = null,
    ) : AsrUploadResult
}

/**
 * 原生上传录音到 TV 端 `/api/asr`。
 *
 * 用 HttpURLConnection 直接 POST，会话 Cookie 从 CookieManager 读取后附到请求头，
 * 不经过 WebView；请求体为 multipart/form-data 二进制音频分片。
 */
class AsrUploader {

    fun upload(baseUrl: String, audio: ByteArray): AsrUploadResult {
val boundary = "Cue" + System.nanoTime().toString(16)
        val connection = (URL("$baseUrl/api/asr").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("Cookie", cookieFor(baseUrl))
        }
        try {
            // 录音定时存在最多一个 tick 的过冲，按服务端 30 秒上限裁掉多余字节，避免 413。
            val bounded = if (audio.size > AsrLimits.MAX_AUDIO_BYTES) {
                audio.copyOf(AsrLimits.MAX_AUDIO_BYTES)
            } else {
                audio
            }
            connection.outputStream.use { output -> writeMultipart(output, boundary, bounded) }
            val status = connection.responseCode
            return parse(status, readBody(connection, status))
        } finally {
            connection.disconnect()
        }
    }

    private fun cookieFor(baseUrl: String): String {
        val cookieManager = CookieManager.getInstance()
        cookieManager.flush()
        return cookieManager.getCookie("$baseUrl/").orEmpty()
    }

    private fun writeMultipart(output: OutputStream, boundary: String, audio: ByteArray) {
        val head = buildString {
            append("--").append(boundary).append("\r\n")
            append("Content-Disposition: form-data; name=\"audio\"; filename=\"audio.pcm\"\r\n")
            append("Content-Type: audio/pcm\r\n")
            append("\r\n")
        }.toByteArray(Charsets.UTF_8)
        val tail = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
        output.write(head)
        output.write(audio)
        output.write(tail)
        output.flush()
    }

    private fun readBody(connection: HttpURLConnection, status: Int): ByteArray {
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            ?: return ByteArray(0)
        return stream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(READ_BUFFER_BYTES)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) {
                    break
                }
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
    }

    private fun parse(status: Int, body: ByteArray): AsrUploadResult {
        val text = body.toString(Charsets.UTF_8)
        if (status in 200..299) {
            val recognized = runCatching { JSONObject(text).optString("text") }.getOrDefault("")
            return AsrUploadResult.Success(recognized)
        }
        return runCatching {
            val json = JSONObject(text)
            AsrUploadResult.Failure(
                code = json.optString("code").ifEmpty { null },
                message = json.optString("error"),
                rawCode = json.optString("rawCode").ifEmpty { null },
            )
        }.getOrElse { AsrUploadResult.Failure(code = null, message = "") }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 30_000
        const val READ_BUFFER_BYTES = 8 * 1024
    }
}
