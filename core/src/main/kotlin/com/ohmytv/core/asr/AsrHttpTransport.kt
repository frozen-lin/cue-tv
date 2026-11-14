package com.ohmytv.core.asr

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/** 传输层的一次 HTTP 响应。 */
class AsrHttpResponse(
    val statusCode: Int,
    val body: ByteArray,
) {
    override fun toString(): String = "AsrHttpResponse(statusCode=$statusCode, bytes=${body.size})"
}

/**
 * ASR HTTP 传输层。
 *
 * core 只使用 HttpURLConnection，不引入 OkHttp/Ktor，保持纯 JVM 与 Android 共用；
 * 测试可注入假实现捕获完整请求。
 */
interface AsrHttpTransport {
    suspend fun post(url: String, headers: Map<String, String>, body: ByteArray): AsrHttpResponse
}

/** 基于 HttpURLConnection 的默认传输层；阻塞 IO 在 IO 调度器中执行。 */
class HttpURLConnectionAsrTransport(
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
) : AsrHttpTransport {

    init {
        require(connectTimeoutMs > 0) { "连接超时必须大于 0" }
        require(readTimeoutMs > 0) { "读取超时必须大于 0" }
    }

    override suspend fun post(
        url: String,
        headers: Map<String, String>,
        body: ByteArray,
    ): AsrHttpResponse = runInterruptible(Dispatchers.IO) { execute(url, headers, body) }

    private fun execute(
        url: String,
        headers: Map<String, String>,
        body: ByteArray,
    ): AsrHttpResponse {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                doOutput = true
                // 不跟随重定向，避免 Authorization 被带到其他主机。
                instanceFollowRedirects = false
                headers.forEach { (name, value) -> setRequestProperty(name, value) }
            }
            connection.outputStream.use { output -> output.write(body) }
            val status = connection.responseCode
            return AsrHttpResponse(status, readBody(connection, status))
        } catch (error: SocketTimeoutException) {
            throw AsrException(AsrErrorCode.TIMEOUT, "语音识别请求超时", error)
        } catch (error: InterruptedIOException) {
            throw CancellationException("语音识别请求已取消", error)
        } catch (error: IOException) {
            throw AsrException(AsrErrorCode.NETWORK, "无法连接语音识别服务", error)
        } finally {
            connection?.disconnect()
        }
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

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS: Int = 10_000
        const val DEFAULT_READ_TIMEOUT_MS: Int = 30_000
        private const val READ_BUFFER_BYTES: Int = 8 * 1024
    }
}
