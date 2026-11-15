package com.ohmytv.server.support
import com.ohmytv.server.TvAgentConfig
import com.ohmytv.server.TvAgentController

import com.ohmytv.core.session.SessionValidation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respondText
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 配置与模型目录接口共用的 JSON 编解码器。 */
internal val routeJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** 统一错误响应；[code] 供网页区分认证失败、超时和手动输入等场景。 */
@Serializable
internal data class ApiError(
    val error: String,
    val code: String? = null,
    val rawCode: String? = null,
)

/**
 * 受保护接口共用的鉴权：局域网、同源、会话 Cookie 和按 IP 限流。
 *
 * 配置档案、模型目录和后续管理接口都复用同一份实现，避免安全边界分叉。
 */
internal suspend fun ApplicationCall.authorizeProtectedRequest(
    controller: TvAgentController,
    config: TvAgentConfig,
): Boolean {
    val clientIp = request.local.remoteAddress
    if (!NetworkAccess.isPrivateOrLoopback(clientIp)) {
        respondApiError(HttpStatusCode.Forbidden, "仅允许在局域网内访问")
        return false
    }
    val origin = request.headers[HttpHeaders.Origin]
    if (origin != null && !NetworkAccess.isSameOrigin(origin, config.port)) {
        respondApiError(HttpStatusCode.Forbidden, "来源站点不被允许")
        return false
    }
    val token = request.cookies[config.sessionCookieName]
    val validation = token?.let { controller.validateSession(it) }
    if (validation !is SessionValidation.Valid) {
        respondApiError(HttpStatusCode.Unauthorized, "未认证或会话已过期，请重新扫码")
        return false
    }
    if (!controller.allowConfigRequest(clientIp)) {
        respondApiError(HttpStatusCode.TooManyRequests, "请求过于频繁，请稍后再试")
        return false
    }
    return true
}

internal suspend fun ApplicationCall.respondApiError(
    status: HttpStatusCode,
    message: String,
    code: String? = null,
    rawCode: String? = null,
) {
    respondJson(status, ApiError(error = message, code = code, rawCode = rawCode))
}

internal suspend inline fun <reified T> ApplicationCall.respondJson(
    status: HttpStatusCode,
    value: T,
) {
    response.headers.append(HttpHeaders.CacheControl, "no-store")
    response.headers.append("X-Content-Type-Options", "nosniff")
    respondText(
        text = routeJson.encodeToString(value),
        contentType = ContentType.Application.Json.withCharset(Charsets.UTF_8),
        status = status,
    )
}
