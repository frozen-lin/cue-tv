package com.ohmytv.agent.accessibility

import android.accessibilityservice.AccessibilityService
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.DeviceChannel
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.ScreenSize
import com.ohmytv.core.device.SwipeDirection
import com.ohmytv.protocol.DeviceLimits
import com.ohmytv.server.TvAgentConfig
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccessibilityDeviceGatewayTest {

    private val config = TvAgentConfig(
        targetPackageName = "com.huawei.himovceie",
        extraAllowedLaunchPackages = setOf("com.ohmytv.mockapp"),
    )

    @Test
    fun `无障碍服务未连接时状态不可用并给出激活引导`() {
        val status = gateway(null).status()

        assertEquals(DeviceChannel.NONE, status.channel)
        assertFalse(status.available)
        assertTrue(status.activationHint?.contains("无障碍") == true)
    }

    @Test
    fun `无障碍服务连接后声明支持观测点击输入启动和滑动`() {
        val status = gateway(FakeSession()).status()

        assertEquals(DeviceChannel.ACCESSIBILITY, status.channel)
        assertTrue(status.available)
        assertTrue(status.capabilities.observe)
        assertTrue(status.capabilities.tap)
        assertTrue(status.capabilities.setText)
        assertTrue(status.capabilities.pressKey)
        assertTrue(status.capabilities.launchApp)
        assertTrue(status.capabilities.swipe)
        assertFalse(status.capabilities.screenshot)
        assertEquals(ScreenSize(1920, 1080), status.screenSize)
    }

    @Test
    fun `启动白名单应用`() = runBlocking {
        val session = FakeSession()
        val result = gateway(session).launchApp("com.huawei.himovceie")

        assertTrue(result.success)
        assertEquals(listOf("com.huawei.himovceie"), session.launched)
    }

    @Test
    fun `拒绝启动白名单外应用`() = runBlocking {
        val session = FakeSession()
        val result = gateway(session).launchApp("com.example.evil")

        assertFalse(result.success)
        assertTrue(session.launched.isEmpty())
    }

    @Test
    fun `目标应用未安装时返回明确错误`() = runBlocking {
        val session = FakeSession(launchOutcome = LaunchOutcome.NOT_FOUND)
        val result = gateway(session).launchApp("com.huawei.himovceie")

        assertFalse(result.success)
        assertTrue(result.error?.contains("未找到") == true)
    }

    @Test
    fun `无障碍未连接时观测返回结构化错误`() = runBlocking {
        val observation = gateway(null).observe()

        assertTrue(observation.nodes.isEmpty())
        assertTrue(observation.error?.contains(ACCESSIBILITY_DISABLED_MESSAGE) == true)
        assertTrue(observation.error?.contains("设置") == true)
    }

    @Test
    fun `没有活动窗口时观测返回结构化错误`() = runBlocking {
        val observation = gateway(FakeSession(window = null)).observe()

        assertTrue(observation.nodes.isEmpty())
        assertTrue(observation.error?.contains("无法读取") == true)
    }

    @Test
    fun `观测返回带路径的 UI 节点`() = runBlocking {
        val root = TestAccessibilityNode(
            children = listOf(TestAccessibilityNode(text = "搜索", isClickable = true)),
        )
        val observation = gateway(FakeSession(window = ActiveWindow(root, "com.example")))
            .observe()

        assertNull(observation.error)
        assertEquals("com.example", observation.packageName)
        assertEquals(listOf("0.0"), observation.nodes.map { it.nodeId })
        assertEquals("搜索", observation.nodes.single().text)
        assertTrue(root.recycled)
    }

    @Test
    fun `按节点路径点击可点击节点`() = runBlocking {
        val target = TestAccessibilityNode(text = "搜索", isClickable = true)
        val root = TestAccessibilityNode(children = listOf(target))
        val result = gateway(FakeSession(window = ActiveWindow(root, "com.example")))
            .tap(nodeId = "0.0")

        assertTrue(result.success)
        assertEquals(1, target.clickCount)
    }

    @Test
    fun `期望文本不匹配时拒绝点击`() = runBlocking {
        val target = TestAccessibilityNode(text = "搜索", isClickable = true)
        val root = TestAccessibilityNode(children = listOf(target))
        val result = gateway(FakeSession(window = ActiveWindow(root, "com.example")))
            .tap(nodeId = "0.0", expectedText = "播放")

        assertFalse(result.success)
        assertTrue(result.error?.contains("界面已变化") == true)
        assertEquals(0, target.clickCount)
    }

    @Test
    fun `期望资源 ID 不匹配时拒绝点击`() = runBlocking {
        val target = TestAccessibilityNode(
            text = "搜索",
            viewIdResourceName = "com.example:id/search",
            isClickable = true,
        )
        val root = TestAccessibilityNode(children = listOf(target))
        val result = gateway(FakeSession(window = ActiveWindow(root, "com.example")))
            .tap(nodeId = "0.0", expectedResourceId = "com.example:id/play")

        assertFalse(result.success)
        assertEquals(0, target.clickCount)
    }

    @Test
    fun `期望区域严重偏移时拒绝点击`() = runBlocking {
        val target = TestAccessibilityNode(
            text = "搜索",
            isClickable = true,
            boundsInScreen = Bounds(10, 20, 200, 80),
        )
        val root = TestAccessibilityNode(children = listOf(target))
        val result = gateway(FakeSession(window = ActiveWindow(root, "com.example")))
            .tap(nodeId = "0.0", expectedBounds = Bounds(500, 500, 700, 600))

        assertFalse(result.success)
        assertEquals(0, target.clickCount)
    }

    @Test
    fun `期望区域小幅漂移时仍允许点击`() = runBlocking {
        val target = TestAccessibilityNode(
            text = "搜索",
            isClickable = true,
            boundsInScreen = Bounds(10, 20, 200, 80),
        )
        val root = TestAccessibilityNode(children = listOf(target))
        val result = gateway(FakeSession(window = ActiveWindow(root, "com.example")))
            .tap(nodeId = "0.0", expectedBounds = Bounds(12, 22, 202, 82))

        assertTrue(result.success)
        assertEquals(1, target.clickCount)
    }

    @Test
    fun `节点不可点击时向上查找可点击祖先`() = runBlocking {
        val child = TestAccessibilityNode(text = "卡片标题")
        val parent = TestAccessibilityNode(isClickable = true, children = listOf(child))
        val root = TestAccessibilityNode(children = listOf(parent))
        val result = gateway(FakeSession(window = ActiveWindow(root, "com.example")))
            .tap(nodeId = "0.0.0")

        assertTrue(result.success)
        assertEquals(1, parent.clickCount)
    }

    @Test
    fun `没有可点击祖先时返回明确错误`() = runBlocking {
        val child = TestAccessibilityNode(text = "静态文本")
        val root = TestAccessibilityNode(children = listOf(child))
        val result = gateway(FakeSession(window = ActiveWindow(root, "com.example")))
            .tap(nodeId = "0.0")

        assertFalse(result.success)
        assertTrue(result.error?.contains("不可点击") == true)
    }

    @Test
    fun `节点路径不存在时返回明确错误`() = runBlocking {
        val root = TestAccessibilityNode(children = listOf(TestAccessibilityNode(text = "搜索")))
        val result = gateway(FakeSession(window = ActiveWindow(root, "com.example")))
            .tap(nodeId = "0.9")

        assertFalse(result.success)
        assertTrue(result.error?.contains("不存在") == true)
    }

    @Test
    fun `非法节点路径被拒绝`() = runBlocking {
        val result = gateway(FakeSession()).tap(nodeId = "search")

        assertFalse(result.success)
        assertTrue(result.error?.contains("格式") == true)
    }

    @Test
    fun `设置文本到指定节点`() = runBlocking {
        val target = TestAccessibilityNode(className = "android.widget.EditText")
        val root = TestAccessibilityNode(children = listOf(target))
        val result = gateway(FakeSession(window = ActiveWindow(root, "com.example")))
            .setText(nodeId = "0.0", text = "庆余年", submit = false)

        assertTrue(result.success)
        assertEquals("庆余年", target.setTextValue)
    }

    @Test
    fun `无障碍通道 submit 为真时返回明确错误`() = runBlocking {
        val target = TestAccessibilityNode(className = "android.widget.EditText")
        val root = TestAccessibilityNode(children = listOf(target))
        val result = gateway(FakeSession(window = ActiveWindow(root, "com.example")))
            .setText(nodeId = "0.0", text = "庆余年", submit = true)

        assertFalse(result.success)
        assertTrue(result.error?.contains("无法提交") == true)
        assertEquals("庆余年", target.setTextValue)
    }

    @Test
    fun `超长文本在查找节点前被拒绝`() = runBlocking {
        val result = gateway(FakeSession()).setText(
            nodeId = "0.0",
            text = "a".repeat(DeviceLimits.MAX_SET_TEXT_LENGTH + 1),
            submit = false,
        )

        assertFalse(result.success)
        assertTrue(result.error?.contains("不能超过") == true)
    }

    @Test
    fun `节点不接受文本输入时返回错误`() = runBlocking {
        val target = TestAccessibilityNode(setTextResult = false)
        val root = TestAccessibilityNode(children = listOf(target))
        val result = gateway(FakeSession(window = ActiveWindow(root, "com.example")))
            .setText(nodeId = "0.0", text = "庆余年", submit = false)

        assertFalse(result.success)
        assertTrue(result.error?.contains("不接受") == true)
    }

    @Test
    fun `返回和主页按键映射为全局动作`() = runBlocking {
        val session = FakeSession()
        val gateway = gateway(session)

        assertTrue(gateway.pressKey(Key.BACK).success)
        assertTrue(gateway.pressKey(Key.HOME).success)

        assertEquals(
            listOf(
                AccessibilityService.GLOBAL_ACTION_BACK,
                AccessibilityService.GLOBAL_ACTION_HOME,
            ),
            session.globalActions,
        )
    }

    @Test
    fun `按键次数会重复执行`() = runBlocking {
        val session = FakeSession()
        val result = gateway(session).pressKey(Key.BACK, count = 2)

        assertTrue(result.success)
        assertEquals(2, session.globalActions.size)
    }

    @Test
    fun `无障碍通道拒绝方向键`() = runBlocking {
        val session = FakeSession()
        val result = gateway(session).pressKey(Key.DPAD_DOWN)

        assertFalse(result.success)
        assertTrue(result.error?.contains("Shizuku") == true)
        assertTrue(session.globalActions.isEmpty())
    }

    @Test
    fun `按键次数越界被拒绝`() = runBlocking {
        val session = FakeSession()
        val result = gateway(session).pressKey(Key.BACK, count = 0)

        assertFalse(result.success)
        assertTrue(session.globalActions.isEmpty())
    }

    @Test
    fun `受保护的本应用设置页拒绝观测和点击`() = runBlocking {
        val protectedConfig = TvAgentConfig(protectedPackageName = "com.ohmytv.agent")
        val observeRoot = TestAccessibilityNode(
            children = listOf(TestAccessibilityNode(text = "保存配置", isClickable = true)),
        )
        val observeGateway = AccessibilityDeviceGateway(
            sessionProvider = {
                FakeSession(window = ActiveWindow(observeRoot, "com.ohmytv.agent"))
            },
            config = protectedConfig,
        )

        val observation = observeGateway.observe()

        assertTrue(observation.error?.contains("设置页") == true)
        assertTrue(observation.nodes.isEmpty())
        assertEquals("com.ohmytv.agent", observation.packageName)
        assertTrue(observeRoot.recycled)

        val tapRoot = TestAccessibilityNode(
            children = listOf(TestAccessibilityNode(text = "保存配置", isClickable = true)),
        )
        val tapGateway = AccessibilityDeviceGateway(
            sessionProvider = {
                FakeSession(window = ActiveWindow(tapRoot, "com.ohmytv.agent"))
            },
            config = protectedConfig,
        )

        val tapResult = tapGateway.tap(nodeId = "0.0")

        assertFalse(tapResult.success)
        assertTrue(tapResult.error?.contains("设置页") == true)
    }

    @Test
    fun `受保护设置页拒绝写入文本`() = runBlocking {
        val root = TestAccessibilityNode(
            children = listOf(TestAccessibilityNode(text = "API Key", className = "android.widget.EditText")),
        )
        val gateway = AccessibilityDeviceGateway(
            sessionProvider = { FakeSession(window = ActiveWindow(root, "com.ohmytv.agent")) },
            config = TvAgentConfig(protectedPackageName = "com.ohmytv.agent"),
        )

        val result = gateway.setText(nodeId = "0.0", text = "secret", submit = false)

        assertFalse(result.success)
        assertTrue(result.error?.contains("设置页") == true)
        assertTrue(root.recycled)
    }

    @Test
    fun `启动应用失败和未安装时返回明确错误`() = runBlocking {
        val failed = gateway(FakeSession(launchOutcome = LaunchOutcome.FAILED))
            .launchApp("com.huawei.himovceie")
        val missing = gateway(FakeSession(launchOutcome = LaunchOutcome.NOT_FOUND))
            .launchApp("com.huawei.himovceie")

        assertFalse(failed.success)
        assertTrue(failed.error?.contains("失败") == true)
        assertFalse(missing.success)
        assertTrue(missing.error?.contains("未找到") == true)
    }

    @Test
    fun `无障碍通道通过手势滑动并明确拒绝截图和媒体状态`() = runBlocking {
        val session = FakeSession()
        val gateway = gateway(session)

        val swipe = gateway.swipe(SwipeDirection.UP, 500L)
        val screenshot = gateway.screenshot("测试")
        val media = gateway.mediaState()
        gateway.waitFor(10L)

        assertTrue(swipe.success)
        assertEquals(SessionGesture.Swipe(960, 810, 960, 270, 500L), session.gestures.single())
        assertTrue(screenshot.isBlack)
        assertTrue(screenshot.error?.contains("截图") == true)
        assertEquals(PlaybackState.UNKNOWN, media.playbackState)
    }

    @Test
    fun `按坐标点击派发手势`() = runBlocking {
        val session = FakeSession()
        val result = gateway(session).tap(nodeId = null, x = 100, y = 200)

        assertTrue(result.success)
        assertEquals(SessionGesture.Tap(100, 200), session.gestures.single())
    }

    @Test
    fun `坐标超出屏幕范围时拒绝点击`() = runBlocking {
        val session = FakeSession()
        val result = gateway(session).tap(nodeId = null, x = 5000, y = 200)

        assertFalse(result.success)
        assertTrue(result.error?.contains("超出") == true)
        assertTrue(session.gestures.isEmpty())
    }

    @Test
    fun `手势派发失败时返回明确错误`() = runBlocking {
        val session = FakeSession(gestureResult = false)
        val tap = gateway(session).tap(nodeId = null, x = 100, y = 200)
        val swipe = gateway(session).swipe(SwipeDirection.LEFT, 300L)

        assertFalse(tap.success)
        assertFalse(swipe.success)
        assertTrue(tap.error?.contains("点击失败") == true)
        assertTrue(swipe.error?.contains("滑动失败") == true)
    }

    @Test
    fun `受保护设置页拒绝坐标点击和滑动`() = runBlocking {
        val session = FakeSession(
            window = ActiveWindow(TestAccessibilityNode(text = "设置"), "com.ohmytv.agent"),
        )
        val gateway = AccessibilityDeviceGateway(
            sessionProvider = { session },
            config = TvAgentConfig(protectedPackageName = "com.ohmytv.agent"),
        )

        val tap = gateway.tap(nodeId = null, x = 100, y = 200)
        val swipe = gateway.swipe(SwipeDirection.UP, 500L)

        assertFalse(tap.success)
        assertFalse(swipe.success)
        assertTrue(tap.error?.contains("设置页") == true)
        assertTrue(swipe.error?.contains("设置页") == true)
        assertTrue(session.gestures.isEmpty())
    }

    private fun gateway(session: AccessibilitySession?): AccessibilityDeviceGateway =
        AccessibilityDeviceGateway(sessionProvider = { session }, config = config)

    private class FakeSession(
        var window: ActiveWindow? = null,
        var launchOutcome: LaunchOutcome = LaunchOutcome.LAUNCHED,
        var globalActionResult: Boolean = true,
        var screen: ScreenSize = ScreenSize(1920, 1080),
        var gestureResult: Boolean = true,
    ) : AccessibilitySession {
        val launched: MutableList<String> = mutableListOf()
        val globalActions: MutableList<Int> = mutableListOf()
        val gestures: MutableList<SessionGesture> = mutableListOf()

        override fun activeWindow(): ActiveWindow? = window

        override fun launchPackage(packageName: String): LaunchOutcome {
            launched += packageName
            return launchOutcome
        }

        override fun performGlobalAction(action: Int): Boolean {
            globalActions += action
            return globalActionResult
        }

        override fun dispatchGesture(gesture: SessionGesture): Boolean {
            gestures += gesture
            return gestureResult
        }

        override fun screenSize(): ScreenSize = screen
    }
}
