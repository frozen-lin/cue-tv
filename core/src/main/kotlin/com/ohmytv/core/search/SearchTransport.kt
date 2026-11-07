package com.ohmytv.core.search

/** 传输层错误分类，编排器据此决定是否切换地址或回退。 */
enum class SearchTransportError {
    CONNECTION_REFUSED,
    TIMEOUT,
    NETWORK,
    IO,
}

/** 传输层结构化异常，避免用字符串匹配判断错误类型。 */
class SearchTransportException(
    val error: SearchTransportError,
    message: String? = null,
    cause: Throwable? = null,
) : Exception(message, cause)

/** 远程搜索接口的原始响应。 */
data class TransportResponse(
    val statusCode: Int,
    val body: String,
)

/** 表单 POST 传输层，独立接口便于 JVM 单测替换。 */
interface SearchTransport {
    suspend fun postForm(url: String, fields: Map<String, String>): TransportResponse
}
