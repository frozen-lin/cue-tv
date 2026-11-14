package com.ohmytv.server
import com.ohmytv.server.support.RealClock
import com.ohmytv.server.routes.installAsrRoutes
import com.ohmytv.server.routes.installConfigRoutes
import com.ohmytv.server.routes.installModelRoutes
import com.ohmytv.server.routes.installPluginRoutes
import com.ohmytv.server.routes.installProfileRoutes
import com.ohmytv.server.support.NetworkAccess
import com.ohmytv.server.support.WebAssets
import com.ohmytv.server.ws.WebSocketConnectionHandler

import io.ktor.http.ContentType
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSocketUpgrade
import io.ktor.server.websocket.WebSockets

// 截图 base64 和大 UI 树会超过 64KB；局域网已配对的会话使用 4MB 上限。
private const val MAX_FRAME_SIZE_BYTES: Long = 4L * 1024L * 1024L
private const val NO_STORE = "no-store"
private const val CONTENT_SECURITY_POLICY =
    "default-src 'none'; style-src 'self'; script-src 'self'; " +
        "font-src 'self'; connect-src 'self' ws: wss:; img-src 'self' data:; " +
        "frame-ancestors 'none'; base-uri 'none'; form-action 'none'"

/**
 * 在 Ktor Application 中安装 TV 端服务器。
 *
 * 测试宿主与生产服务器共用这一个入口，保证协议边界只有一份实现。
 */
fun Application.installTvAgent(
    config: TvAgentConfig = TvAgentConfig(),
    controller: TvAgentController = TvAgentController(RealClock(), config),
) {
    install(WebSockets) {
        maxFrameSize = MAX_FRAME_SIZE_BYTES
    }
    routing {
        installHomeRoute(controller, config)
        installAssetRoutes()
        installPhoneAppRoute(controller)
        installWebSocketRoute(controller, config)
        installConfigRoutes(controller, config)
        installModelRoutes(controller, config)
        installAsrRoutes(controller, config)
        installProfileRoutes(controller, config)
        installPluginRoutes(controller, config)
    }
}

/**
 * 静态资源与首页同源；资源本身不含凭证，但仍加安全响应头。
 * Vite 产物统一放在 /assets 前缀下，旧的手写 /app.js、/app.css 已删除。
 */
private fun Route.installAssetRoutes() {
    get("/assets/{path...}") {
        val path = call.parameters.getAll("path").orEmpty().joinToString("/")
        val bytes = WebAssets.asset(path)
        if (bytes == null) {
            call.respond(HttpStatusCode.NotFound)
            return@get
        }
        call.applySecurityHeaders()
        call.respondBytes(bytes, contentTypeFor(path))
    }
}

/**
 * 手机 App 下载入口。
 *
 * APK 在构建时内置到 TV 应用 assets；未内置时返回可读提示。
 * 与二维码页面一样只限制局域网，不要求配对会话。
 */
private fun Route.installPhoneAppRoute(controller: TvAgentController) {
    get("/app.apk") {
        val clientIp = call.request.local.remoteAddress
        if (call.rejectIfNotLan(clientIp)) {
            return@get
        }
        val stream = controller.phoneAppApkProvider?.invoke()
        if (stream == null) {
            call.respondText(
                text = "手机 App 未内置，请在电脑上用 adb install 安装",
                contentType = ContentType.Text.Plain.withCharset(Charsets.UTF_8),
                status = HttpStatusCode.NotFound,
            )
            return@get
        }
        val bytes = stream.use { it.readBytes() }
        call.response.header(
            HttpHeaders.ContentDisposition,
            "attachment; filename=\"ohmytv-phone.apk\"",
        )
        call.respondBytes(bytes, ContentType.Application.OctetStream, HttpStatusCode.OK)
    }
}

private fun contentTypeFor(path: String): ContentType {
    return when (path.substringAfterLast('.', "").lowercase()) {
        "js", "mjs" -> ContentType.Text.JavaScript.withCharset(Charsets.UTF_8)
        "css" -> ContentType.Text.CSS.withCharset(Charsets.UTF_8)
        "json", "map" -> ContentType.Application.Json
        "svg" -> ContentType.Image.SVG
        "png" -> ContentType.Image.PNG
        "jpg", "jpeg" -> ContentType.Image.JPEG
        "gif" -> ContentType.Image.GIF
        "webp" -> ContentType("image", "webp")
        "ico" -> ContentType("image", "x-icon")
        "woff" -> ContentType("font", "woff")
        "woff2" -> ContentType("font", "woff2")
        "ttf" -> ContentType("font", "ttf")
        "otf" -> ContentType("font", "otf")
        else -> ContentType.Application.OctetStream
    }
}

private fun Route.installHomeRoute(controller: TvAgentController, config: TvAgentConfig) {
    get("/") {
        val clientIp = call.request.local.remoteAddress
        if (call.rejectIfNotLan(clientIp)) {
            return@get
        }
        val pairToken = call.request.queryParameters["pair"]
        if (pairToken == null) {
            call.respondWebPage()
        } else {
            call.redeemPairing(pairToken, clientIp, controller, config)
        }
    }
}

private suspend fun ApplicationCall.redeemPairing(
    pairToken: String,
    clientIp: String,
    controller: TvAgentController,
    config: TvAgentConfig,
) {
    if (!controller.allowPairingRequest(clientIp)) {
        respondTooManyRequests()
        return
    }
    when (val outcome = controller.redeemPairing(pairToken, clientIp)) {
        is PairingOutcome.Success -> {
            response.cookies.append(
                Cookie(
                    name = config.sessionCookieName,
                    value = outcome.sessionToken,
                    maxAge = (config.sessionTtlMillis / 1000L)
                        .coerceIn(0L, Int.MAX_VALUE.toLong())
                        .toInt(),
                    path = "/",
                    httpOnly = true,
                    extensions = mapOf("SameSite" to "Strict"),
                ),
            )
            response.headers.append(HttpHeaders.CacheControl, NO_STORE)
            respondRedirect("/", permanent = false)
        }

        is PairingOutcome.Failure -> respondForbidden(outcome.message)
    }
}

private suspend fun ApplicationCall.respondWebPage() {
    applySecurityHeaders()
    respondText(
        text = WebAssets.indexHtml,
        contentType = ContentType.Text.Html.withCharset(Charsets.UTF_8),
    )
}

private fun Route.installWebSocketRoute(controller: TvAgentController, config: TvAgentConfig) {
    get("/ws") {
        val clientIp = call.request.local.remoteAddress
        if (call.rejectIfNotLan(clientIp)) {
            return@get
        }
        if (!call.validateOrigin(config.port)) {
            return@get
        }
        if (!controller.allowWebSocketUpgrade(clientIp)) {
            call.respondTooManyRequests()
            return@get
        }

        val cookieToken = call.request.cookies[config.sessionCookieName]
        call.respond(
            WebSocketUpgrade(call, null, false) {
                WebSocketConnectionHandler(
                    session = this,
                    clientIp = clientIp,
                    cookieToken = cookieToken,
                    controller = controller,
                    config = config,
                ).run()
            },
        )
    }
}

private suspend fun ApplicationCall.rejectIfNotLan(clientIp: String): Boolean {
    if (NetworkAccess.isPrivateOrLoopback(clientIp)) {
        return false
    }
    respondForbidden("仅允许在局域网内访问")
    return true
}

/**
 * Origin 必须存在，且 host 为私有/回环 IP 或 localhost，端口等于服务端口。
 * 不读取 Host 头，避免 DNS 重绑定伪造同源。
 */
private suspend fun ApplicationCall.validateOrigin(expectedPort: Int): Boolean {
    val origin = request.headers[HttpHeaders.Origin]
    if (origin != null && NetworkAccess.isSameOrigin(origin, expectedPort)) {
        return true
    }
    respondForbidden("来源站点不被允许")
    return false
}

private fun ApplicationCall.applySecurityHeaders() {
    response.headers.append(HttpHeaders.CacheControl, NO_STORE)
    response.headers.append("X-Content-Type-Options", "nosniff")
    response.headers.append("X-Frame-Options", "DENY")
    response.headers.append("Referrer-Policy", "no-referrer")
    response.headers.append("Content-Security-Policy", CONTENT_SECURITY_POLICY)
}

private suspend fun ApplicationCall.respondForbidden(message: String) {
    response.headers.append(HttpHeaders.CacheControl, NO_STORE)
    respondText(
        text = message,
        contentType = ContentType.Text.Plain.withCharset(Charsets.UTF_8),
        status = HttpStatusCode.Forbidden,
    )
}

private suspend fun ApplicationCall.respondTooManyRequests() {
    response.headers.append(HttpHeaders.CacheControl, NO_STORE)
    respondText(
        text = "请求过于频繁，请稍后再试",
        contentType = ContentType.Text.Plain.withCharset(Charsets.UTF_8),
        status = HttpStatusCode.TooManyRequests,
    )
}
