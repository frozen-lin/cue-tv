package com.ohmytv.server

import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.ProtocolJson
import com.ohmytv.protocol.ServerMessage
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.ModelCatalogGateway
import com.ohmytv.core.playback.PlaybackOrchestratorPort
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.settings.LlmConfigTester
import com.ohmytv.core.settings.ProfileRepository
import com.ohmytv.core.settings.SettingsRepository
import com.ohmytv.core.status.RuntimeStatusProvider
import com.ohmytv.testkit.FakeClock
import com.ohmytv.testkit.FakeDeviceGateway
import com.ohmytv.testkit.FakeLlm
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TvAgentServerTest {
    @Test
    fun `正确配对后可以加载网页并通过 WebSocket 回显文字`() = testApplication {
        val controller = startAgent()
        val pairingToken = controller.issuePairingToken().token

        val pairingResponse = pairingClient().get("/?pair=$pairingToken")
        assertEquals(HttpStatusCode.Found, pairingResponse.status)
        val setCookie = pairingResponse.headers.getAll(HttpHeaders.SetCookie).orEmpty().joinToString(";")
        assertTrue(setCookie.contains("HttpOnly"), "会话 Cookie 必须带 HttpOnly")
        assertTrue(setCookie.contains("SameSite=Strict"), "会话 Cookie 必须带 SameSite=Strict")
        val cookie = assertNotNull(pairingResponse.sessionCookie(), "配对成功必须下发会话 Cookie")

        val page = pairingClient().get("/")
        assertEquals(HttpStatusCode.OK, page.status)
        assertTrue(page.bodyAsText().contains("/assets/"), "首页应引用 Vite 构建资源")
        assertEquals("nosniff", page.headers["X-Content-Type-Options"])
        val csp = assertNotNull(page.headers["Content-Security-Policy"])
        assertTrue(csp.contains("font-src 'self'"), "字体必须只允许同源加载")
        assertTrue(csp.contains("script-src 'self'"), "脚本必须只允许同源加载")
        assertTrue(csp.contains("style-src 'self'"), "样式必须只允许同源加载")
        assertFalse(csp.contains("unsafe-inline"), "CSS/JS 已外置，不应再允许内联执行")

        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())

        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        assertEquals(
            ServerMessage.State(state = "received", detail = "打开影视仓搜索庆余年并播放"),
            ws.receiveMessage(),
        )
        assertEquals("打开影视仓搜索庆余年并播放", controller.lastText.value)
        ws.close()
    }

    @Test
    fun `错误令牌返回 403`() = testApplication {
        startAgent()

        val response = pairingClient().get("/?pair=wrong-token")

        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertTrue(response.bodyAsText().contains("配对失败"))
    }

    @Test
    fun `过期令牌返回 403`() = testApplication {
        val clock = FakeClock()
        val controller = startAgent(clock)
        val pairingToken = controller.issuePairingToken().token
        clock.advanceBy(10 * 60 * 1000L + 1L)

        val response = pairingClient().get("/?pair=$pairingToken")

        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertTrue(response.bodyAsText().contains("已过期"))
    }

    @Test
    fun `重复使用的令牌返回 403`() = testApplication {
        val controller = startAgent()
        val pairingToken = controller.issuePairingToken().token
        pairingClient().get("/?pair=$pairingToken")

        val response = pairingClient().get("/?pair=$pairingToken")

        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertTrue(response.bodyAsText().contains("已被使用"))
    }

    @Test
    fun `未在时限内认证的 WebSocket 会被关闭`() = testApplication {
        startAgent(authTimeoutMillis = 150)
        val ws = websocketClient().openSession()

        val reason = withTimeout(5_000) { ws.closeReason.await() }

        assertEquals(4401.toShort(), reason?.code)
    }

    @Test
    fun `第二台设备被拒绝且第一台保持连接`() = testApplication {
        val controller = startAgent()
        val firstCookie = pairingClient().pairAndGetCookie(controller)
        val secondCookie = pairingClient().pairAndGetCookie(controller)
        val wsClient = websocketClient()

        val first = wsClient.openSession(firstCookie)
        assertEquals(ServerMessage.State(state = "connected"), first.receiveMessage())

        val second = wsClient.openSession(secondCookie)
        val rejection = second.receiveMessage()
        assertIs<ServerMessage.Error>(rejection)
        val reason = withTimeout(5_000) { second.closeReason.await() }
        assertEquals(CloseReason.Codes.VIOLATED_POLICY.code, reason?.code)

        first.sendClientMessage(ClientMessage.Text("第一台设备仍在控制"))
        assertEquals(
            ServerMessage.State(state = "received", detail = "第一台设备仍在控制"),
            first.receiveMessage(),
        )
        first.close()
    }

    @Test
    fun `断线后可用同一个会话 Cookie 重连`() = testApplication {
        val controller = startAgent()
        val cookie = pairingClient().pairAndGetCookie(controller)
        val wsClient = websocketClient()

        val first = wsClient.openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), first.receiveMessage())
        first.close()
        withTimeout(5_000) {
            while (controller.connection.value == TvConnectionState.CONNECTED) {
                delay(20)
            }
        }

        val second = wsClient.openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), second.receiveMessage())
        second.sendClientMessage(ClientMessage.Text("重连成功"))
        assertEquals(
            ServerMessage.State(state = "received", detail = "重连成功"),
            second.receiveMessage(),
        )
        second.close()
    }

    @Test
    fun `同一会话的新连接可以接管未释放的旧连接`() = testApplication {
        val controller = startAgent()
        val cookie = pairingClient().pairAndGetCookie(controller)
        val wsClient = websocketClient()

        val first = wsClient.openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), first.receiveMessage())

        // 模拟手机网络切换：旧连接尚未被服务端感知，新连接使用同一会话接管。
        val second = wsClient.openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), second.receiveMessage())

        first.sendClientMessage(ClientMessage.Text("旧连接不应生效"))
        assertIs<ServerMessage.Error>(first.receiveMessage())
        val reason = withTimeout(5_000) { first.closeReason.await() }
        assertEquals(CloseReason.Codes.VIOLATED_POLICY.code, reason?.code)

        second.sendClientMessage(ClientMessage.Text("新连接生效"))
        assertEquals(
            ServerMessage.State(state = "received", detail = "新连接生效"),
            second.receiveMessage(),
        )
        second.close()
    }

    @Test
    fun `缺少 Origin 的 WebSocket 请求被拒绝`() = testApplication {
        startAgent()

        val response = pairingClient().get("/ws")

        assertEquals(HttpStatusCode.Forbidden, response.status)
    }

    @Test
    fun `超长文字被拒绝且连接保持可用`() = testApplication {
        val controller = startAgent()
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())

        ws.sendClientMessage(ClientMessage.Text("a".repeat(1_001)))
        assertIs<ServerMessage.Error>(ws.receiveMessage())

        ws.sendClientMessage(ClientMessage.Text("长度正常的文字"))
        assertEquals(
            ServerMessage.State(state = "received", detail = "长度正常的文字"),
            ws.receiveMessage(),
        )
        ws.close()
    }

    @Test
    fun `会话超过二十四小时后 WS 消息循环主动关闭`() = testApplication {
        val clock = FakeClock()
        val controller = startAgent(clock)
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())

        clock.advanceBy(24 * 60 * 60 * 1000L + 1L)
        ws.sendClientMessage(ClientMessage.Text("过期后的消息"))

        assertIs<ServerMessage.Error>(ws.receiveMessage())
        val reason = withTimeout(5_000) { ws.closeReason.await() }
        assertEquals(4401.toShort(), reason?.code)
    }

    @Test
    fun `未认证 WS 连接数超过上限时被拒绝`() = testApplication {
        val controller = startAgent(authTimeoutMillis = 60_000L)
        val wsClient = websocketClient()
        val sessions = mutableListOf<DefaultClientWebSocketSession>()
        repeat(8) {
            sessions += wsClient.openSession()
        }
        withTimeout(5_000) {
            while (controller.unauthenticatedConnectionCount() < 8) {
                delay(20)
            }
        }

        val rejected = wsClient.openSession()
        assertIs<ServerMessage.Error>(rejected.receiveMessage())
        val reason = withTimeout(5_000) { rejected.closeReason.await() }
        assertEquals(CloseReason.Codes.TRY_AGAIN_LATER.code, reason?.code)

        sessions.forEach { runCatching { it.close() } }
    }

    @Test
    fun `配对兑换超过限流返回 429`() = testApplication {
        startAgent()
        repeat(10) {
            val response = pairingClient().get("/?pair=wrong-$it")
            assertEquals(HttpStatusCode.Forbidden, response.status)
        }

        val limited = pairingClient().get("/?pair=wrong-final")

        assertEquals(HttpStatusCode.TooManyRequests, limited.status)
        assertTrue(limited.bodyAsText().contains("频繁"))
    }

    @Test
    fun `测试夹具可注入假设备网关假 LLM 与假时钟`() = testApplication {
        val device = FakeDeviceGateway()
        val llm = FakeLlm()
        val controller = startAgent(deviceGateway = device, llmClient = llm)
        assertSame(device, controller.deviceGateway)
        assertSame(llm, controller.llmClient)

        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())
        ws.sendClientMessage(ClientMessage.Text("夹具协议往返"))
        assertEquals(
            ServerMessage.State(state = "received", detail = "夹具协议往返"),
            ws.receiveMessage(),
        )
        ws.close()
    }

    @Test
    fun `没有 Cookie 时可以用 auth 消息认证`() = testApplication {
        val controller = startAgent()
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession()

        ws.sendClientMessage(ClientMessage.Auth(cookie))

        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())
        ws.close()
    }

    @Test
    fun `即使 Host 与 Origin 一致也拒绝非私有域名`() = testApplication {
        startAgent()

        val response = pairingClient().get("/ws") {
            header(HttpHeaders.Host, "evil.test:8080")
            header(HttpHeaders.Origin, "http://evil.test:8080")
        }

        assertEquals(HttpStatusCode.Forbidden, response.status)
    }

    @Test
    fun `Origin 端口与服务端口不一致时被拒绝`() = testApplication {
        startAgent()

        val response = pairingClient().get("/ws") {
            header(HttpHeaders.Origin, "http://localhost:9090")
        }

        assertEquals(HttpStatusCode.Forbidden, response.status)
    }

    @Test
    fun `非法 JSON 和取消消息都有明确响应且连接保持可用`() = testApplication {
        val controller = startAgent()
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())

        ws.send(Frame.Text("{这不是合法 JSON"))
        assertIs<ServerMessage.Error>(ws.receiveMessage())

        ws.send(Frame.Text("""{"type":"unknown-message"}"""))
        assertIs<ServerMessage.Error>(ws.receiveMessage())

        ws.sendClientMessage(ClientMessage.Cancel)
        assertIs<ServerMessage.State>(ws.receiveMessage())

        ws.sendClientMessage(ClientMessage.Text("取消之后仍可发送"))
        assertEquals(
            ServerMessage.State(state = "received", detail = "取消之后仍可发送"),
            ws.receiveMessage(),
        )
        ws.close()
    }

    @Test
    fun `GET app-apk 未内置时返回 404`() = testApplication {
        startAgent()

        val response = pairingClient().get("/app.apk")

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertTrue(response.bodyAsText().contains("未内置"))
    }

    @Test
    fun `GET app-apk 内置时返回 APK 字节`() = testApplication {
        val apk = "fake-apk-bytes".toByteArray()
        startAgent(phoneAppApkProvider = { apk.inputStream() })

        val response = pairingClient().get("/app.apk")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(
            "attachment; filename=\"ohmytv-phone.apk\"",
            response.headers[HttpHeaders.ContentDisposition],
        )
        val bytes = response.bodyAsText(Charsets.ISO_8859_1).toByteArray(Charsets.ISO_8859_1)
        assertTrue(apk.contentEquals(bytes))
    }
}

internal fun ApplicationTestBuilder.startAgent(
    clock: FakeClock = FakeClock(),
    authTimeoutMillis: Long = 1_000L,
    deviceGateway: DeviceGateway? = null,
    llmClient: LlmClient? = null,
    searchGateway: SearchGateway? = null,
    playbackOrchestratorPort: PlaybackOrchestratorPort? = null,
    playbackRunner: com.ohmytv.core.playback.PlaybackRunner? = null,
    taskCache: com.ohmytv.core.cache.TaskCache? = null,
    targetAppVersion: String? = null,
    settingsRepository: SettingsRepository? = null,
    profileRepository: ProfileRepository? = null,
    asrSettingsRepository: com.ohmytv.core.asr.AsrSettingsRepository? = null,
    asrClient: com.ohmytv.core.asr.AsrClient? = null,
    modelCatalog: ModelCatalogGateway? = null,
    statusProvider: RuntimeStatusProvider? = null,
    accessibilityEnabler: com.ohmytv.core.status.AccessibilityEnabler? = null,
    phoneAppApkProvider: (() -> java.io.InputStream?)? = null,
    llmConfigTester: LlmConfigTester? = null,
    localConfirmationGate: com.ohmytv.core.agent.AgentConfirmationGate? = null,
    auditLogger: com.ohmytv.core.audit.AuditLogger = com.ohmytv.core.audit.NoopAuditLogger,
    config: TvAgentConfig = TvAgentConfig(
        authTimeoutMillis = authTimeoutMillis,
        // 模拟生产装配：目标包名由激活插件注入，不再使用写死默认值。
        targetPackageName = "com.huawei.himovceie",
    ),
): TvAgentController {
    val controller = TvAgentController(
        clock = clock,
        config = config,
        deviceGateway = deviceGateway,
        llmClient = llmClient,
        searchGateway = searchGateway,
        playbackOrchestratorPort = playbackOrchestratorPort,
        playbackRunner = playbackRunner,
        taskCache = taskCache,
        targetAppVersion = targetAppVersion,
        settingsRepository = settingsRepository,
        profileRepository = profileRepository,
        asrSettingsRepository = asrSettingsRepository,
        asrClient = asrClient,
        modelCatalog = modelCatalog,
        statusProvider = statusProvider,
        accessibilityEnabler = accessibilityEnabler,
        phoneAppApkProvider = phoneAppApkProvider,
        llmConfigTester = llmConfigTester,
        localConfirmationGate = localConfirmationGate,
        // Agent 测试默认激活影视仓插件，保持既有行为断言不变。
        activeAppPlugin = com.ohmytv.core.apps.tvbox.TvBoxPlugin(),
        auditLogger = auditLogger,
    )
    application { installTvAgent(config, controller) }
    return controller
}

internal fun ApplicationTestBuilder.pairingClient(): HttpClient = createClient {
    followRedirects = false
}

/**
 * 首页只包含 Vue 挂载点和 Vite 资源引用；测试断言用户可见内容时读取完整资源包。
 */
internal suspend fun ApplicationTestBuilder.webBundle(): String {
    val client = pairingClient()
    val html = client.get("/").bodyAsText()
    val assetPaths = Regex("""(?:src|href)="(/assets/[^"]+)"""")
        .findAll(html)
        .map { it.groupValues[1] }
        .filter { it.endsWith(".js") || it.endsWith(".css") }
        .toList()
    val assets = assetPaths.map { path -> client.get(path).bodyAsText() }
    return (listOf(html) + assets).joinToString("\n")
}

internal fun ApplicationTestBuilder.websocketClient(): HttpClient = createClient {
    install(WebSockets)
}

internal suspend fun HttpClient.pairAndGetCookie(controller: TvAgentController): String {
    val token = controller.issuePairingToken().token
    val response = get("/?pair=$token")
    check(response.status == HttpStatusCode.Found) { "配对应成功，实际状态 ${response.status}" }
    return checkNotNull(response.sessionCookie()) { "配对响应缺少会话 Cookie" }
}

internal fun HttpResponse.sessionCookie(): String? {
    return headers.getAll(HttpHeaders.SetCookie)
        .orEmpty()
        .asSequence()
        .map { it.trim() }
        .firstOrNull { it.startsWith(TvAgentConfig().sessionCookieName + "=") }
        ?.substringAfter('=')
        ?.substringBefore(';')
}

internal suspend fun HttpClient.openSession(
    cookie: String? = null,
    origin: String = "http://localhost:8080",
): DefaultClientWebSocketSession =
    webSocketSession("/ws") {
        header(HttpHeaders.Origin, origin)
        if (cookie != null) {
            header(HttpHeaders.Cookie, "${TvAgentConfig().sessionCookieName}=$cookie")
        }
    }

/**
 * 读取下一条消息。默认跳过连接建立时推送的 task_status，
 * 需要断言任务状态的测试显式传入 includeTaskStatus = true。
 */
internal suspend fun DefaultClientWebSocketSession.receiveMessage(
    includeTaskStatus: Boolean = false,
): ServerMessage {
    while (true) {
        val frame = withTimeout(5_000) { incoming.receive() }
        check(frame is Frame.Text) { "期望文本帧，实际收到 $frame" }
        val message = ProtocolJson.decodeFromString(ServerMessage.serializer(), frame.readText())
        if (!includeTaskStatus && message is ServerMessage.TaskStatus) {
            continue
        }
        return message
    }
}

internal suspend fun DefaultClientWebSocketSession.sendClientMessage(message: ClientMessage) {
    send(Frame.Text(ProtocolJson.encodeToString(ClientMessage.serializer(), message)))
}
