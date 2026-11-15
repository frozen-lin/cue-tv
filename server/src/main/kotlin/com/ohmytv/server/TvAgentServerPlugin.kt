package com.ohmytv.server
import com.ohmytv.server.support.RealClock
import com.ohmytv.server.routes.installAsrRoutes
import com.ohmytv.server.routes.installConfigRoutes
import com.ohmytv.server.routes.installModelRoutes
import com.ohmytv.server.routes.installPluginRoutes
import com.ohmytv.server.routes.installProfileRoutes
import com.ohmytv.server.support.NetworkAccess
import com.ohmytv.server.support.WebAssets
import com.ohmytv.server.support.respondApiError
import com.ohmytv.server.support.respondJson
import com.ohmytv.server.support.routeJson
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
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSocketUpgrade
import io.ktor.server.websocket.WebSockets
import io.ktor.util.date.GMTDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString

// 截图 base64 和大 UI 树会超过 64KB；局域网已配对的会话使用 4MB 上限。
private const val MAX_FRAME_SIZE_BYTES: Long = 4L * 1024L * 1024L
private const val NO_STORE = "no-store"
/** 设备名上限；电视端设备列表与 DEVICE_BUSY 文案都要放得下。 */
private const val MAX_DEVICE_NAME_LENGTH: Int = 24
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
        installPairingRoutes(controller, config)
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
            "attachment; filename=\"cue-phone.apk\"",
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

/** 配对请求体：令牌来自二维码，设备名由手机提交，占用提示与移除列表都用它辨认设备。 */
@Serializable
internal data class PairRequest(
    val token: String = "",
    val deviceName: String = "",
)

/** 配对响应：凭据明文只在这里下发一次，手机自行保存后不再回传。 */
@Serializable
internal data class PairResponse(
    val deviceId: String,
    val deviceName: String,
    val credential: String,
)

/** 清除本机配对的结果：只表示本机 Cookie 已删除，不涉及电视端设备。 */
@Serializable
internal data class PairClearedResponse(
    val cleared: Boolean,
)

private fun Route.installPairingRoutes(controller: TvAgentController, config: TvAgentConfig) {
    // 第一步：校验二维码令牌并返回手机网页外壳，不消费令牌也不下发凭据。
    get("/") {
        val clientIp = call.request.local.remoteAddress
        if (call.rejectIfNotLan(clientIp)) {
            return@get
        }
        val pairToken = call.request.queryParameters["pair"]
        if (pairToken == null) {
            call.respondWebPage()
            return@get
        }
        if (!controller.allowPairingRequest(clientIp)) {
            call.respondTooManyRequests()
            return@get
        }
        val rejection = controller.inspectPairingToken(pairToken)
        if (rejection == null) {
            call.respondWebPage()
        } else {
            call.respondForbidden(rejection.message)
        }
    }

    // 第二步：手机提交设备名后兑换令牌，服务端签发长期凭据并下发 Cookie。
    post("/api/pair") {
        val clientIp = call.request.local.remoteAddress
        if (call.rejectIfNotLan(clientIp)) {
            return@post
        }
        // 同源校验与 Cookie 的 SameSite=Strict 一起挡住跨站提交。
        if (!call.validateOrigin(config.port)) {
            return@post
        }
        if (!controller.allowPairingRequest(clientIp)) {
            call.respondTooManyRequests()
            return@post
        }
        val request = runCatching {
            routeJson.decodeFromString<PairRequest>(call.receiveText())
        }.getOrNull()
        if (request == null) {
            call.respondApiError(HttpStatusCode.BadRequest, "配对请求格式不正确")
            return@post
        }
        val deviceName = request.deviceName.trim()
        if (deviceName.isEmpty() || deviceName.length > MAX_DEVICE_NAME_LENGTH) {
            call.respondApiError(
                HttpStatusCode.BadRequest,
                "设备名不能为空，且不超过 $MAX_DEVICE_NAME_LENGTH 个字符",
            )
            return@post
        }
        when (val outcome = controller.redeemPairing(request.token, clientIp, deviceName)) {
            is PairingOutcome.Success -> {
                call.applySessionCookie(config, outcome.credential)
                call.respondJson(
                    HttpStatusCode.OK,
                    PairResponse(
                        deviceId = outcome.deviceId,
                        deviceName = outcome.deviceName,
                        credential = outcome.credential,
                    ),
                )
            }

            is PairingOutcome.Failure -> call.respondApiError(HttpStatusCode.Forbidden, outcome.message)
        }
    }

    // 第三步（可选）：清除本机凭据。Cookie 是 HttpOnly，页面脚本删不掉，
    // 只能由服务端下发同名过期 Cookie；电视端的已配对设备保持不动，移除设备仍走电视主页。
    post("/api/pair/clear") {
        val clientIp = call.request.local.remoteAddress
        if (call.rejectIfNotLan(clientIp)) {
            return@post
        }
        if (!call.validateOrigin(config.port)) {
            return@post
        }
        call.clearSessionCookie(config)
        call.respondJson(HttpStatusCode.OK, PairClearedResponse(cleared = true))
    }
}

/**
 * 下发长期凭据 Cookie。
 *
 * 用 10 年量级的 Max-Age 而不是会话 Cookie：配对是一次性动作，关掉浏览器不该要求重扫。
 * 旧版本下发的 24 小时 Cookie 由于服务端不再有对应凭据，升级后一律走 4401 重新配对。
 */
private fun ApplicationCall.applySessionCookie(config: TvAgentConfig, credential: String) {
    response.cookies.append(
        Cookie(
            name = config.sessionCookieName,
            value = credential,
            maxAge = PERSISTENT_SESSION_MAX_AGE_SECONDS,
            path = "/",
            httpOnly = true,
            extensions = mapOf("SameSite" to "Strict"),
        ),
    )
    response.headers.append(HttpHeaders.CacheControl, NO_STORE)
}

/**
 * 同名 Cookie 改为空值并立即过期，浏览器会丢弃凭据；电视端设备记录不受影响。
 *
 * 只能用 Expires 而不能用 Max-Age=0：Ktor 只在 maxAge > 0 时才输出 Max-Age 属性。
 */
private fun ApplicationCall.clearSessionCookie(config: TvAgentConfig) {
    response.cookies.append(
        Cookie(
            name = config.sessionCookieName,
            value = "",
            expires = GMTDate.START,
            path = "/",
            httpOnly = true,
            extensions = mapOf("SameSite" to "Strict"),
        ),
    )
    response.headers.append(HttpHeaders.CacheControl, NO_STORE)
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
