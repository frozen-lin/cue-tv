package com.ohmytv.server

import com.ohmytv.core.apps.tvbox.TvBoxPlugin
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.DeviceCapabilities
import com.ohmytv.core.device.DeviceChannel
import com.ohmytv.core.device.DeviceStatus
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.ScreenSize
import com.ohmytv.core.device.Screenshot
import com.ohmytv.core.device.SensitiveFieldRegistry
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.device.ShizukuState
import com.ohmytv.core.device.SwipeDirection
import com.ohmytv.core.device.UiNode
import com.ohmytv.protocol.BoundsDto
import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.DeviceActionNames
import com.ohmytv.protocol.DeviceLimits
import com.ohmytv.protocol.ServerMessage
import com.ohmytv.testkit.DeviceAction
import com.ohmytv.testkit.FakeClock
import com.ohmytv.testkit.FakeDeviceGateway
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.websocket.close
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeviceCommandTest {

    @BeforeTest
    fun installPluginSensitiveFields() {
        SensitiveTextRedactor.installFieldRegistry(
            SensitiveFieldRegistry.of(TvBoxPlugin().sensitiveFields),
        )
    }

    @AfterTest
    fun resetSensitiveFields() {
        SensitiveTextRedactor.installFieldRegistry(SensitiveFieldRegistry.EMPTY)
    }

    @Test
    fun `网页包含电视控制面板与设备状态入口`() = testApplication {
        startAgent()

        val page = pairingClient().get("/")

        assertEquals(HttpStatusCode.OK, page.status)
        val body = webBundle()
        assertTrue(body.contains("设备"))
        assertTrue(body.contains("遥控"))
        assertTrue(body.contains("运行状态"))
        assertTrue(body.contains("启动目标应用"))
    }

    @Test
    fun `单连接设备命令超过每秒上限时被拒绝`() = testApplication {
        val clock = FakeClock()
        val controller = startAgent(clock = clock, deviceGateway = FakeDeviceGateway())
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())

        repeat(10) {
            ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.OBSERVE))
            assertIs<ServerMessage.Observation>(ws.receiveMessage())
        }

        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.OBSERVE))
        val limited = assertIs<ServerMessage.ActionResult>(ws.receiveMessage())
        assertFalse(limited.success)
        assertTrue(limited.error?.contains("频繁") == true)

        clock.advanceBy(1_000L)
        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.OBSERVE))
        assertIs<ServerMessage.Observation>(ws.receiveMessage())
        ws.close()
    }

    @Test
    fun `设备状态请求不受设备命令限流影响`() = testApplication {
        val clock = FakeClock()
        val controller = startAgent(clock = clock, deviceGateway = FakeDeviceGateway())
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())

        repeat(20) {
            ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.STATUS))
            assertIs<ServerMessage.DeviceStatus>(ws.receiveMessage())
        }
        ws.close()
    }

    @Test
    fun `设备状态返回无障碍能力与目标包名`() = testApplication {
        val device = FakeDeviceGateway()
        val ws = connect(device)

        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.STATUS))

        val message = assertIs<ServerMessage.DeviceStatus>(ws.receiveMessage())
        assertEquals("accessibility", message.status.channel)
        assertTrue(message.status.available)
        assertTrue(message.status.capabilities.observe)
        assertTrue(message.status.capabilities.tap)
        assertFalse(message.status.capabilities.screenshot)
        assertEquals("com.huawei.himovceie", message.status.targetPackageName)
        ws.close()
    }

    @Test
    fun `无障碍服务未启用时状态包含激活引导`() = testApplication {
        val disabled = DeviceStatus(
            channel = DeviceChannel.NONE,
            available = false,
            message = "无障碍服务未启用",
            activationHint = "在电视上打开 设置 > 无障碍 > 电视语音代理",
        )
        val ws = connect(FakeDeviceGateway(deviceStatus = disabled))

        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.STATUS))

        val message = assertIs<ServerMessage.DeviceStatus>(ws.receiveMessage())
        assertFalse(message.status.available)
        assertEquals("none", message.status.channel)
        assertTrue(message.status.activationHint?.contains("无障碍") == true)
        ws.close()
    }

    @Test
    fun `启动应用并记录动作`() = testApplication {
        val device = FakeDeviceGateway()
        val ws = connect(device)

        ws.sendClientMessage(
            ClientMessage.Device(
                action = DeviceActionNames.LAUNCH_APP,
                packageName = "com.huawei.himovceie",
            ),
        )

        assertEquals(
            ServerMessage.ActionResult(action = "launch_app", success = true),
            ws.receiveMessage(),
        )
        assertEquals(listOf(DeviceAction.LaunchApp("com.huawei.himovceie")), device.actions)
        ws.close()
    }

    @Test
    fun `拒绝启动黑名单应用`() = testApplication {
        val device = FakeDeviceGateway()
        val controller = startAgent(
            deviceGateway = device,
            config = TvAgentConfig(
                targetPackageName = "com.huawei.himovceie",
                deniedLaunchPackages = setOf("com.example.evil"),
            ),
        )
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())

        ws.sendClientMessage(
            ClientMessage.Device(
                action = DeviceActionNames.LAUNCH_APP,
                packageName = "com.example.evil",
            ),
        )

        val result = assertIs<ServerMessage.ActionResult>(ws.receiveMessage())
        assertFalse(result.success)
        assertTrue(result.error?.contains("不允许") == true)
        assertTrue(device.actions.isEmpty())
        ws.close()
    }

    @Test
    fun `拒绝格式错误的包名`() = testApplication {
        val device = FakeDeviceGateway()
        val ws = connect(device)

        ws.sendClientMessage(
            ClientMessage.Device(
                action = DeviceActionNames.LAUNCH_APP,
                packageName = "com.example; rm -rf /",
            ),
        )

        val result = assertIs<ServerMessage.ActionResult>(ws.receiveMessage())
        assertFalse(result.success)
        assertTrue(device.actions.isEmpty())
        ws.close()
    }

    @Test
    fun `读取界面返回扁平节点`() = testApplication {
        val observation = Observation(
            packageName = "com.huawei.himovceie",
            timestampMs = 123L,
            // 真实网关返回扁平节点列表，层级只由 nodeId 路径表达。
            nodes = listOf(
                UiNode(
                    nodeId = "0",
                    className = "android.widget.FrameLayout",
                    bounds = Bounds(0, 0, 1920, 1080),
                ),
                UiNode(
                    nodeId = "0.0",
                    text = "搜索",
                    resourceId = "com.huawei.himovceie:id/search",
                    className = "android.widget.Button",
                    bounds = Bounds(10, 20, 200, 80),
                    clickable = true,
                    focused = true,
                ),
                UiNode(
                    nodeId = "0.0.1",
                    text = "深层文本",
                    bounds = Bounds(20, 30, 100, 60),
                ),
            ),
        )
        val ws = connect(FakeDeviceGateway(observation = observation))

        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.OBSERVE))

        val message = assertIs<ServerMessage.Observation>(ws.receiveMessage())
        assertEquals("com.huawei.himovceie", message.observation.packageName)
        assertEquals(123L, message.observation.timestampMs)
        assertEquals(
            listOf("0", "0.0", "0.0.1"),
            message.observation.nodes.map { it.nodeId },
        )
        assertEquals(listOf(0, 1, 2), message.observation.nodes.map { it.depth })
        val button = message.observation.nodes[1]
        assertEquals("搜索", button.text)
        assertEquals(10, button.bounds.left)
        assertTrue(button.clickable)
        assertTrue(button.focused)
        assertNull(message.observation.error)
        ws.close()
    }

    @Test
    fun `读取失败时观测携带结构化错误`() = testApplication {
        val observation = Observation(error = "无法读取当前界面")
        val ws = connect(FakeDeviceGateway(observation = observation))

        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.OBSERVE))

        val message = assertIs<ServerMessage.Observation>(ws.receiveMessage())
        assertEquals("无法读取当前界面", message.observation.error)
        assertTrue(message.observation.nodes.isEmpty())
        ws.close()
    }

    @Test
    fun `按节点 ID 点击并记录动作`() = testApplication {
        val device = FakeDeviceGateway()
        val ws = connect(device)

        ws.sendClientMessage(
            ClientMessage.Device(
                action = DeviceActionNames.TAP,
                nodeId = "0.2.1",
                expectedText = "搜索",
                expectedResourceId = "com.huawei.himovceie:id/search",
                expectedBounds = BoundsDto(10, 20, 200, 80),
            ),
        )

        assertEquals(
            ServerMessage.ActionResult(action = "tap", success = true),
            ws.receiveMessage(),
        )
        assertEquals(
            listOf(
                DeviceAction.Tap(
                    nodeId = "0.2.1",
                    x = null,
                    y = null,
                    expectedText = "搜索",
                    expectedResourceId = "com.huawei.himovceie:id/search",
                    expectedBounds = Bounds(10, 20, 200, 80),
                ),
            ),
            device.actions,
        )
        ws.close()
    }

    @Test
    fun `非法期望区域被拒绝`() = testApplication {
        val device = FakeDeviceGateway()
        val ws = connect(device)

        ws.sendClientMessage(
            ClientMessage.Device(
                action = DeviceActionNames.TAP,
                nodeId = "0.2.1",
                expectedBounds = BoundsDto(100, 100, 100, 200),
            ),
        )

        val result = assertIs<ServerMessage.ActionResult>(ws.receiveMessage())
        assertFalse(result.success)
        assertTrue(device.actions.isEmpty())
        ws.close()
    }

    @Test
    fun `设置文本被转发`() = testApplication {
        val device = FakeDeviceGateway()
        val ws = connect(device)

        ws.sendClientMessage(
            ClientMessage.Device(
                action = DeviceActionNames.SET_TEXT,
                nodeId = "0.1",
                text = "庆余年",
                submit = true,
            ),
        )

        assertEquals(
            ServerMessage.ActionResult(action = "set_text", success = true),
            ws.receiveMessage(),
        )
        assertEquals(listOf(DeviceAction.SetText("0.1", "庆余年", true)), device.actions)
        ws.close()
    }

    @Test
    fun `超长设置文本被拒绝`() = testApplication {
        val device = FakeDeviceGateway()
        val ws = connect(device)

        ws.sendClientMessage(
            ClientMessage.Device(
                action = DeviceActionNames.SET_TEXT,
                nodeId = "0.1",
                text = "a".repeat(201),
            ),
        )

        val result = assertIs<ServerMessage.ActionResult>(ws.receiveMessage())
        assertFalse(result.success)
        assertTrue(device.actions.isEmpty())
        ws.close()
    }

    @Test
    fun `非法节点 ID 被拒绝`() = testApplication {
        val device = FakeDeviceGateway()
        val ws = connect(device)

        ws.sendClientMessage(
            ClientMessage.Device(action = DeviceActionNames.TAP, nodeId = "0; reboot"),
        )

        val result = assertIs<ServerMessage.ActionResult>(ws.receiveMessage())
        assertFalse(result.success)
        assertTrue(device.actions.isEmpty())
        ws.close()
    }

    @Test
    fun `返回和主页按键被转发`() = testApplication {
        val device = FakeDeviceGateway()
        val ws = connect(device)

        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.PRESS_KEY, key = "back"))
        assertEquals(
            ServerMessage.ActionResult(action = "press_key", success = true),
            ws.receiveMessage(),
        )
        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.PRESS_KEY, key = "HOME"))
        assertEquals(
            ServerMessage.ActionResult(action = "press_key", success = true),
            ws.receiveMessage(),
        )

        assertEquals(
            listOf(DeviceAction.PressKey(Key.BACK, 1), DeviceAction.PressKey(Key.HOME, 1)),
            device.actions,
        )
        ws.close()
    }

    @Test
    fun `未知按键返回明确错误`() = testApplication {
        val device = FakeDeviceGateway()
        val ws = connect(device)

        ws.sendClientMessage(
            ClientMessage.Device(action = DeviceActionNames.PRESS_KEY, key = "NOT_A_KEY"),
        )

        val result = assertIs<ServerMessage.ActionResult>(ws.receiveMessage())
        assertFalse(result.success)
        assertTrue(result.error?.contains("不支持的按键") == true)
        assertTrue(device.actions.isEmpty())
        ws.close()
    }

    @Test
    fun `未知设备动作返回明确错误`() = testApplication {
        val device = FakeDeviceGateway()
        val ws = connect(device)

        ws.sendClientMessage(ClientMessage.Device(action = "shell_exec"))

        val result = assertIs<ServerMessage.ActionResult>(ws.receiveMessage())
        assertFalse(result.success)
        assertTrue(result.error?.contains("不支持的动作") == true)
        assertTrue(device.actions.isEmpty())
        ws.close()
    }

    @Test
    fun `没有设备网关时返回不可用状态`() = testApplication {
        val controller = startAgent()
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())

        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.STATUS))

        val status = assertIs<ServerMessage.DeviceStatus>(ws.receiveMessage())
        assertFalse(status.status.available)
        assertEquals("none", status.status.channel)

        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.OBSERVE))
        val result = assertIs<ServerMessage.ActionResult>(ws.receiveMessage())
        assertFalse(result.success)
        ws.close()
    }

    @Test
    fun `黑名单为空时允许启动任意应用`() = testApplication {
        val device = FakeDeviceGateway()
        val controller = startAgent(
            deviceGateway = device,
            config = TvAgentConfig(
                targetPackageName = "com.huawei.himovceie",
                deniedLaunchPackages = emptySet(),
            ),
        )
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())

        ws.sendClientMessage(
            ClientMessage.Device(
                action = DeviceActionNames.LAUNCH_APP,
                packageName = "com.huawei.himovceie",
            ),
        )

        assertEquals(
            ServerMessage.ActionResult(action = "launch_app", success = true),
            ws.receiveMessage(),
        )
        assertEquals(listOf(DeviceAction.LaunchApp("com.huawei.himovceie")), device.actions)
        ws.close()
    }

    @Test
    fun `设备状态返回 Shizuku 状态与屏幕尺寸`() = testApplication {
        val device = FakeDeviceGateway(
            deviceStatus = DeviceStatus(
                channel = DeviceChannel.SHIZUKU,
                available = true,
                capabilities = DeviceCapabilities(
                    observe = true,
                    tap = true,
                    pressKey = true,
                    launchApp = true,
                    screenshot = true,
                    mediaState = true,
                    dumpUi = true,
                    swipe = true,
                ),
                shizukuState = ShizukuState.READY,
                screenSize = ScreenSize(1920, 1080),
            ),
        )
        val ws = connect(device)

        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.STATUS))

        val message = assertIs<ServerMessage.DeviceStatus>(ws.receiveMessage())
        assertEquals("shizuku", message.status.channel)
        assertEquals("ready", message.status.shizukuState)
        assertEquals(1920, message.status.screenWidth)
        assertEquals(1080, message.status.screenHeight)
        assertTrue(message.status.capabilities.dumpUi)
        assertTrue(message.status.capabilities.swipe)
        ws.close()
    }

    @Test
    fun `截图动作返回 base64 与黑屏标记`() = testApplication {
        val bytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2)
        val device = FakeDeviceGateway(
            screenshot = Screenshot(bytes = bytes, isBlack = true),
        )
        val ws = connect(device)

        ws.sendClientMessage(
            ClientMessage.Device(action = DeviceActionNames.SCREENSHOT, reason = "验证换源"),
        )

        val message = assertIs<ServerMessage.Screenshot>(ws.receiveMessage())
        assertEquals("image/png", message.screenshot.mimeType)
        assertEquals(
            java.util.Base64.getEncoder().encodeToString(bytes),
            message.screenshot.dataBase64,
        )
        assertTrue(message.screenshot.isBlack)
        assertEquals("验证换源", message.screenshot.reason)
        assertNull(message.screenshot.error)
        assertEquals(listOf(DeviceAction.ScreenshotAction("验证换源")), device.actions)
        ws.close()
    }

    @Test
    fun `截图过大时返回结构化错误`() = testApplication {
        val device = FakeDeviceGateway(
            screenshot = Screenshot(
                bytes = ByteArray(DeviceLimits.MAX_SCREENSHOT_BYTES + 1),
                isBlack = false,
            ),
        )
        val ws = connect(device)

        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.SCREENSHOT))

        val message = assertIs<ServerMessage.Screenshot>(ws.receiveMessage())
        assertNull(message.screenshot.dataBase64)
        assertTrue(message.screenshot.error?.contains("过大") == true)
        ws.close()
    }

    @Test
    fun `截图原因过长被拒绝`() = testApplication {
        val device = FakeDeviceGateway()
        val ws = connect(device)

        ws.sendClientMessage(
            ClientMessage.Device(
                action = DeviceActionNames.SCREENSHOT,
                reason = "原".repeat(DeviceLimits.MAX_REASON_LENGTH + 1),
            ),
        )

        val result = assertIs<ServerMessage.ActionResult>(ws.receiveMessage())
        assertFalse(result.success)
        assertTrue(device.actions.isEmpty())
        ws.close()
    }

    @Test
    fun `媒体状态动作返回播放信息`() = testApplication {
        val device = FakeDeviceGateway(
            mediaState = MediaState(
                playbackState = PlaybackState.PLAYING,
                positionMs = 12_345L,
                durationMs = 7_200_000L,
                volume = 6,
            ),
        )
        val ws = connect(device)

        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.MEDIA_STATE))

        val message = assertIs<ServerMessage.MediaState>(ws.receiveMessage())
        assertEquals("playing", message.mediaState.playbackState)
        assertEquals(12_345L, message.mediaState.positionMs)
        assertEquals(7_200_000L, message.mediaState.durationMs)
        assertEquals(6, message.mediaState.volume)
        assertEquals(listOf(DeviceAction.ReadMediaState), device.actions)
        ws.close()
    }

    @Test
    fun `UI dump 动作返回观测并记录原因`() = testApplication {
        val device = FakeDeviceGateway(
            observation = Observation(
                packageName = "com.huawei.himovceie",
                nodes = listOf(
                    UiNode(
                        nodeId = "0.0",
                        text = "搜索",
                        bounds = Bounds(0, 0, 100, 50),
                        clickable = true,
                    ),
                ),
            ),
        )
        val ws = connect(device)

        ws.sendClientMessage(
            ClientMessage.Device(action = DeviceActionNames.DUMP_UI, reason = "Agent 观测"),
        )

        val message = assertIs<ServerMessage.Observation>(ws.receiveMessage())
        assertEquals(listOf("0.0"), message.observation.nodes.map { it.nodeId })
        assertEquals(listOf(DeviceAction.DumpUi("Agent 观测")), device.actions)
        ws.close()
    }

    @Test
    fun `滑动参数校验并转发`() = testApplication {
        val device = FakeDeviceGateway()
        val ws = connect(device)

        ws.sendClientMessage(
            ClientMessage.Device(
                action = DeviceActionNames.SWIPE,
                direction = "up",
                durationMs = 500L,
            ),
        )
        assertEquals(
            ServerMessage.ActionResult(action = "swipe", success = true),
            ws.receiveMessage(),
        )
        assertEquals(listOf(DeviceAction.Swipe(SwipeDirection.UP, 500L)), device.actions)

        ws.sendClientMessage(
            ClientMessage.Device(action = DeviceActionNames.SWIPE, direction = "diagonal", durationMs = 500L),
        )
        assertFalse(assertIs<ServerMessage.ActionResult>(ws.receiveMessage()).success)

        ws.sendClientMessage(
            ClientMessage.Device(action = DeviceActionNames.SWIPE, direction = "up", durationMs = 99L),
        )
        assertFalse(assertIs<ServerMessage.ActionResult>(ws.receiveMessage()).success)

        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.SWIPE, direction = "up"))
        assertFalse(assertIs<ServerMessage.ActionResult>(ws.receiveMessage()).success)
        ws.close()
    }

    @Test
    fun `按键次数校验并转发`() = testApplication {
        val device = FakeDeviceGateway()
        val ws = connect(device)

        ws.sendClientMessage(
            ClientMessage.Device(
                action = DeviceActionNames.PRESS_KEY,
                key = "DPAD_DOWN",
                count = 3,
            ),
        )
        assertEquals(
            ServerMessage.ActionResult(action = "press_key", success = true),
            ws.receiveMessage(),
        )
        assertEquals(listOf(DeviceAction.PressKey(Key.DPAD_DOWN, 3)), device.actions)

        ws.sendClientMessage(
            ClientMessage.Device(action = DeviceActionNames.PRESS_KEY, key = "BACK", count = 0),
        )
        assertFalse(assertIs<ServerMessage.ActionResult>(ws.receiveMessage()).success)

        ws.sendClientMessage(
            ClientMessage.Device(action = DeviceActionNames.PRESS_KEY, key = "BACK", count = 11),
        )
        assertFalse(assertIs<ServerMessage.ActionResult>(ws.receiveMessage()).success)
        ws.close()
    }

    @Test
    fun `坐标点击校验屏幕范围并转发`() = testApplication {
        val device = FakeDeviceGateway(
            deviceStatus = FakeDeviceGateway.DEFAULT_STATUS.copy(
                screenSize = ScreenSize(1920, 1080),
            ),
        )
        val ws = connect(device)

        ws.sendClientMessage(
            ClientMessage.Device(action = DeviceActionNames.TAP, x = 960, y = 540),
        )
        assertEquals(
            ServerMessage.ActionResult(action = "tap", success = true),
            ws.receiveMessage(),
        )
        assertEquals(
            listOf(DeviceAction.Tap(nodeId = null, x = 960, y = 540)),
            device.actions,
        )

        ws.sendClientMessage(
            ClientMessage.Device(action = DeviceActionNames.TAP, x = 1920, y = 540),
        )
        assertFalse(assertIs<ServerMessage.ActionResult>(ws.receiveMessage()).success)

        ws.sendClientMessage(
            ClientMessage.Device(action = DeviceActionNames.TAP, x = -1, y = 540),
        )
        assertFalse(assertIs<ServerMessage.ActionResult>(ws.receiveMessage()).success)

        ws.sendClientMessage(
            ClientMessage.Device(action = DeviceActionNames.TAP, x = 100),
        )
        assertFalse(assertIs<ServerMessage.ActionResult>(ws.receiveMessage()).success)
        ws.close()
    }

    @Test
    fun `观测 DTO 脱敏播放地址与 URL`() = testApplication {
        val device = FakeDeviceGateway(
            observation = Observation(
                nodes = listOf(
                    UiNode(
                        nodeId = "0.0",
                        text = "http://10.0.0.2:9978/live.m3u8?token=abc",
                        bounds = Bounds(0, 0, 100, 50),
                    ),
                    UiNode(
                        nodeId = "0.1",
                        text = "magnet:?xt=urn:btih:0123",
                        resourceId = "com.huawei.himovceie:id/tvPlayUrl",
                        bounds = Bounds(0, 60, 100, 110),
                    ),
                ),
            ),
        )
        val ws = connect(device)

        ws.sendClientMessage(ClientMessage.Device(action = DeviceActionNames.OBSERVE))

        val message = assertIs<ServerMessage.Observation>(ws.receiveMessage())
        val texts = message.observation.nodes.mapNotNull { it.text }
        assertTrue(texts.isNotEmpty())
        texts.forEach { text ->
            assertFalse(text.contains("10.0.0.2"))
            assertFalse(text.contains("token=abc"))
            assertFalse(text.contains("magnet:"))
        }
        ws.close()
    }

    @Test
    fun `网页包含 Shizuku 状态与完整控制按钮`() = testApplication {
        startAgent()

        val body = webBundle()

        assertTrue(body.contains("Shizuku"))
        assertTrue(body.contains("截图"))
        assertTrue(body.contains("UI dump"))
        assertTrue(body.contains("媒体状态"))
        assertTrue(body.contains("方向上"))
        assertTrue(body.contains("音量加"))
        assertTrue(body.contains("音量减"))
    }

    private suspend fun ApplicationTestBuilder.connect(
        device: FakeDeviceGateway,
    ): DefaultClientWebSocketSession {
        val controller = startAgent(deviceGateway = device)
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())
        return ws
    }
}
