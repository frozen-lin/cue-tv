package com.ohmytv.core.search

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.ConnectException
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.util.logging.Logger

/**
 * 使用 HttpURLConnection 的表单 POST 传输层。
 *
 * 选择它而不是 Ktor client 或 java.net.http，是因为 Android 10 可用且不增加依赖。
 * 日志只记录状态码和响应长度，绝不记录响应体。
 */
class HttpUrlConnectionSearchTransport(
    private val connectTimeoutMs: Int = 3_000,
    private val readTimeoutMs: Int = 5_000,
    private val maxBodyChars: Int = 8,
) : SearchTransport {
    init {
        require(connectTimeoutMs > 0) { "连接超时必须大于 0" }
        require(readTimeoutMs > 0) { "读取超时必须大于 0" }
        require(maxBodyChars > 0) { "响应体读取上限必须大于 0" }
    }

    override suspend fun postForm(
        url: String,
        fields: Map<String, String>,
    ): TransportResponse = withContext(Dispatchers.IO) {
        val body = encodeForm(fields)
        val connection = try {
            URL(url).openConnection(Proxy.NO_PROXY)
        } catch (error: Exception) {
            throw SearchTransportException(SearchTransportError.NETWORK, "搜索地址格式不正确", error)
        }

        try {
            (connection as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                useCaches = false
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                setRequestProperty("Accept", "text/plain")
            }

            try {
                connection.connect()
            } catch (error: SocketTimeoutException) {
                throw SearchTransportException(SearchTransportError.TIMEOUT, "连接远程搜索服务超时", error)
            } catch (error: ConnectException) {
                throw SearchTransportException(SearchTransportError.CONNECTION_REFUSED, "远程搜索服务未监听", error)
            } catch (error: IOException) {
                throw SearchTransportException(SearchTransportError.NETWORK, "连接远程搜索服务失败", error)
            }

            try {
                connection.outputStream.use { output ->
                    output.write(body.toByteArray(Charsets.UTF_8))
                }
            } catch (error: SocketTimeoutException) {
                throw SearchTransportException(SearchTransportError.TIMEOUT, "发送搜索请求超时", error)
            } catch (error: IOException) {
                throw SearchTransportException(SearchTransportError.IO, "发送搜索请求失败", error)
            }

            val statusCode = try {
                connection.responseCode
            } catch (error: SocketTimeoutException) {
                throw SearchTransportException(SearchTransportError.TIMEOUT, "读取搜索响应超时", error)
            } catch (error: IOException) {
                throw SearchTransportException(SearchTransportError.IO, "读取搜索响应失败", error)
            }

            val responseBody = try {
                val stream = if (statusCode in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }
                stream?.use { input ->
                    val reader = input.bufferedReader(Charsets.UTF_8)
                    readLimited(reader, maxBodyChars)
                }.orEmpty()
            } catch (error: SocketTimeoutException) {
                throw SearchTransportException(SearchTransportError.TIMEOUT, "读取搜索响应超时", error)
            } catch (error: IOException) {
                throw SearchTransportException(SearchTransportError.IO, "读取搜索响应失败", error)
            }

            logger.info("远程搜索响应状态=$statusCode 长度=${responseBody.length}")
            TransportResponse(statusCode = statusCode, body = responseBody)
        } finally {
            runCatching { (connection as java.net.HttpURLConnection).disconnect() }
        }
    }

    private fun encodeForm(fields: Map<String, String>): String =
        fields.entries.joinToString("&") { (key, value) ->
            "${URLEncoder.encode(key, Charsets.UTF_8.name())}=" +
                URLEncoder.encode(value, Charsets.UTF_8.name())
        }

    private fun readLimited(reader: java.io.Reader, limit: Int): String {
        val buffer = CharArray(limit)
        var total = 0
        while (total < limit) {
            val read = reader.read(buffer, total, limit - total)
            if (read < 0) {
                break
            }
            total += read
        }
        return String(buffer, 0, total)
    }

    private companion object {
        val logger: Logger = Logger.getLogger(HttpUrlConnectionSearchTransport::class.java.name)
    }
}
