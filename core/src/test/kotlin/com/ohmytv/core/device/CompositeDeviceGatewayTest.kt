package com.ohmytv.core.device

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CompositeDeviceGatewayTest {

    private val accessibilityStatus = DeviceStatus(
        channel = DeviceChannel.ACCESSIBILITY,
        available = true,
        capabilities = DeviceCapabilities(
            observe = true,
            tap = true,
            setText = true,
            pressKey = true,
            launchApp = true,
            swipe = true,
        ),
        message = "无障碍通道已就绪",
    )

    private val shizukuReadyStatus = DeviceStatus(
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
        screenSize = ScreenSize(1920, 1080),
    )

    private val nodeObservation = Observation(
        packageName = "com.huawei.himovceie",
        nodes = listOf(
            UiNode(
                nodeId = "0.0",
                text = "搜索",
                bounds = Bounds(0, 0, 100, 50),
            ),
        ),
    )

    private val editableObservation = Observation(
        packageName = "com.huawei.himovceie",
        nodes = listOf(
            UiNode(
                nodeId = "0.0",
                text = "搜索框",
                resourceId = "com.huawei.himovceie:id/etSearch",
                bounds = Bounds(0, 0, 100, 50),
            ),
        ),
    )

    @Test
    fun `Shizuku 可用时状态以 Shizuku 为主通道并保留无障碍文本输入`() {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus)
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        val status = composite.status()

        assertEquals(DeviceChannel.SHIZUKU, status.channel)
        assertTrue(status.available)
        assertEquals(ShizukuState.READY, status.shizukuState)
        assertTrue(status.capabilities.screenshot)
        assertTrue(status.capabilities.setText)
        assertEquals(ScreenSize(1920, 1080), status.screenSize)
        assertTrue(status.message!!.contains("无障碍"))
    }

    @Test
    fun `无障碍就绪时观测优先无障碍`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus)
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        composite.observe()

        assertEquals(listOf("observe"), accessibility.calls)
        assertTrue(shizuku.calls.isEmpty())
    }

    @Test
    fun `显式 UI dump 同样优先无障碍`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus)
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        composite.dumpUi("测试")

        assertEquals(listOf("dump"), accessibility.calls)
        assertTrue(shizuku.calls.isEmpty())
    }

    @Test
    fun `无障碍观测失败时回退 Shizuku 并切换点击来源`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus, observation = nodeObservation)
        val accessibility = FakeGateway(
            accessibilityStatus,
            observation = Observation(error = "读取界面失败"),
        )
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        val observation = composite.observe()
        val result = composite.tap(nodeId = "0.0")

        assertNull(observation.error)
        assertEquals(listOf("observe"), accessibility.calls)
        assertEquals(listOf("observe", "tap:0.0"), shizuku.calls)
        assertTrue(result.success)
    }

    @Test
    fun `两条通道都失败时保留双方错误`() = runBlocking {
        val shizuku = FakeGateway(
            shizukuReadyStatus,
            observation = Observation(error = "读取 UI 树失败"),
        )
        val accessibility = FakeGateway(
            accessibilityStatus,
            observation = Observation(error = "无法读取当前界面"),
        )
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        val observation = composite.observe()

        assertEquals(
            "无障碍读取失败：无法读取当前界面；Shizuku 回退失败：读取 UI 树失败",
            observation.error,
        )
        assertEquals(listOf("observe"), accessibility.calls)
        assertEquals(listOf("observe"), shizuku.calls)
    }

    @Test
    fun `无障碍读取失败且 Shizuku 不可用时返回无障碍错误`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus.copy(available = false))
        val accessibility = FakeGateway(
            accessibilityStatus,
            observation = Observation(error = "读取界面失败"),
        )
        val composite = composite(shizuku, accessibility, { ShizukuState.NOT_RUNNING })

        val observation = composite.observe()

        assertEquals("读取界面失败", observation.error)
        assertEquals(listOf("observe"), accessibility.calls)
        assertTrue(shizuku.calls.isEmpty())
    }

    @Test
    fun `两个通道都不可用时观测返回无障碍错误`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus.copy(available = false))
        val accessibility = FakeGateway(
            accessibilityStatus.copy(available = false),
            observation = Observation(error = "无障碍服务未启用"),
        )
        val composite = composite(shizuku, accessibility, { ShizukuState.NOT_RUNNING })

        val observation = composite.observe()

        assertEquals("无障碍服务未启用", observation.error)
        assertEquals(listOf("observe"), accessibility.calls)
        assertTrue(shizuku.calls.isEmpty())
    }

    @Test
    fun `无障碍读取失败时显式 dump 回退 Shizuku`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(
            accessibilityStatus,
            observation = Observation(error = "读取界面失败"),
        )
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        val observation = composite.dumpUi("测试")

        assertNull(observation.error)
        assertEquals(listOf("dump"), accessibility.calls)
        assertEquals(listOf("dump"), shizuku.calls)
    }

    @Test
    fun `显式 dump 被截断时回退 Shizuku 而普通观测仍用无障碍`() = runBlocking {
        val truncated = Observation(
            packageName = "com.huawei.himovceie",
            truncated = true,
        )
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus, observation = truncated)
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        composite.observe()
        composite.dumpUi("测试")

        assertEquals(listOf("observe", "dump"), accessibility.calls)
        assertEquals(listOf("dump"), shizuku.calls)
    }

    @Test
    fun `无障碍返回受保护错误时不回退 Shizuku`() = runBlocking {
        val protectedError = Observation(
            packageName = "com.ohmytv.agent",
            error = "不允许读取本机应用界面",
        )
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus, observation = protectedError)
        val composite = CompositeDeviceGateway(
            shizuku = shizuku,
            accessibility = accessibility,
            shizukuStateProvider = { ShizukuState.READY },
            protectedPackagesProvider = { setOf("com.ohmytv.agent") },
        )

        val observation = composite.observe()

        assertTrue(observation.error!!.contains("不允许"))
        assertEquals(listOf("observe"), accessibility.calls)
        assertTrue(shizuku.calls.isEmpty())
    }

    @Test
    fun `无障碍不可用时仍用 Shizuku 观测`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus.copy(available = false))
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        composite.observe()

        assertEquals(listOf("observe"), shizuku.calls)
        assertTrue(accessibility.calls.isEmpty())
    }

    @Test
    fun `Shizuku 不可用时降级到无障碍并给出激活引导`() {
        val shizuku = FakeGateway(shizukuReadyStatus.copy(available = false))
        val accessibility = FakeGateway(accessibilityStatus)
        val composite = composite(shizuku, accessibility, { ShizukuState.BINDER_DEAD })

        val status = composite.status()

        assertEquals(DeviceChannel.ACCESSIBILITY, status.channel)
        assertTrue(status.available)
        assertEquals(ShizukuState.BINDER_DEAD, status.shizukuState)
        assertFalse(status.capabilities.screenshot)
        assertFalse(status.capabilities.mediaState)
        assertTrue(status.capabilities.observe)
        assertTrue(status.message!!.contains("降级"))
        assertTrue(status.activationHint!!.contains("adb connect"))
    }

    @Test
    fun `两个通道都不可用时返回无通道`() {
        val shizuku = FakeGateway(shizukuReadyStatus.copy(available = false))
        val accessibility = FakeGateway(
            accessibilityStatus.copy(channel = DeviceChannel.NONE, available = false),
        )
        val composite = composite(shizuku, accessibility, { ShizukuState.NOT_INSTALLED })

        val status = composite.status()

        assertEquals(DeviceChannel.NONE, status.channel)
        assertFalse(status.available)
        assertTrue(status.activationHint!!.contains("adb connect"))
    }

    @Test
    fun `观测与点击路由到最近一次观测来源`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus, observation = nodeObservation)
        val composite = composite(shizuku, accessibility, { ShizukuState.NOT_RUNNING })

        composite.observe()
        composite.tap(nodeId = "0.0")

        assertTrue(shizuku.calls.isEmpty())
        assertEquals(listOf("observe"), accessibility.calls.filter { it == "observe" })
        assertTrue(accessibility.calls.contains("tap:0.0"))
    }

    @Test
    fun `点击不在最近观测中的节点被拒绝`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus, observation = nodeObservation)
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        composite.observe()
        val result = composite.tap(nodeId = "0.9")

        assertFalse(result.success)
        assertTrue(result.error!!.contains("过期"))
        assertTrue(accessibility.calls.none { it.startsWith("tap") })
    }

    @Test
    fun `无障碍不可用时 Shizuku 观测后点击路由到 Shizuku`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus, observation = nodeObservation)
        val accessibility = FakeGateway(accessibilityStatus.copy(available = false))
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        composite.dumpUi("测试")
        composite.tap(nodeId = "0.0")

        assertEquals(listOf("dump", "tap:0.0"), shizuku.calls)
        assertTrue(accessibility.calls.isEmpty())
    }

    @Test
    fun `观测来源通道不可用时拒绝点击而不是跨通道`() = runBlocking {
        var state = ShizukuState.NOT_RUNNING
        val shizuku = FakeGateway(shizukuReadyStatus.copy(available = false))
        val accessibility = FakeGateway(accessibilityStatus, observation = nodeObservation)
        val composite = composite(shizuku, accessibility) { state }
        composite.observe()

        // 无障碍来源失效，同时 Shizuku 变为可用；旧 nodeId 仍必须拒绝，不能跨通道复用。
        accessibility.statusValue = accessibilityStatus.copy(available = false)
        shizuku.statusValue = shizukuReadyStatus
        state = ShizukuState.READY
        val result = composite.tap(nodeId = "0.0")

        assertFalse(result.success)
        assertTrue(result.error!!.contains("重新读取"))
        assertTrue(shizuku.calls.none { it.startsWith("tap") })
    }

    @Test
    fun `尚未观测时拒绝按节点点击`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus)
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        val result = composite.tap(nodeId = "0.0")

        assertFalse(result.success)
        assertTrue(result.error!!.contains("先读取界面"))
    }

    @Test
    fun `点击使用调用方提供的观测快照校验并路由`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus, observation = nodeObservation)
        val composite = composite(shizuku, accessibility, { ShizukuState.NOT_RUNNING })
        val snapshot = nodeObservation.copy(source = DeviceChannel.ACCESSIBILITY)

        val result = composite.tap(nodeId = "0.0", expectedObservation = snapshot)

        assertTrue(result.success)
        assertTrue(accessibility.calls.contains("tap:0.0"))
        assertTrue(shizuku.calls.isEmpty())
    }

    @Test
    fun `调用方快照缺少节点时拒绝点击`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus, observation = nodeObservation)
        val composite = composite(shizuku, accessibility, { ShizukuState.NOT_RUNNING })

        val result = composite.tap(
            nodeId = "0.9",
            expectedObservation = nodeObservation.copy(source = DeviceChannel.ACCESSIBILITY),
        )

        assertFalse(result.success)
        assertTrue(result.error!!.contains("过期"))
        assertTrue(accessibility.calls.none { it.startsWith("tap") })
    }

    @Test
    fun `不支持的动作返回结构化原因`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus.copy(available = false))
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        val result = composite.setText("0.0", "庆余年", submit = false)

        assertFalse(result.success)
        assertTrue(result.unsupported)
        assertNotNull(result.reason)
    }

    @Test
    fun `文本输入始终优先无障碍通道`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus, observation = editableObservation)
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        val result = composite.setText("0.0", "庆余年", submit = false)

        assertTrue(result.success)
        assertTrue(accessibility.calls.contains("setText:0.0"))
        assertTrue(shizuku.calls.isEmpty())
    }

    @Test
    fun `跨通道 setText 前重新观测并拒绝已变化的节点`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus, observation = editableObservation)
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        val result = composite.setText(
            nodeId = "0.0",
            text = "庆余年",
            submit = false,
            expectedText = "旧文本",
            expectedResourceId = "id/etSearch",
            expectedBounds = Bounds(0, 0, 100, 50),
        )

        assertFalse(result.success)
        assertTrue(result.error!!.contains("节点已变化"))
        assertTrue(accessibility.calls.none { it.startsWith("setText") })
    }

    @Test
    fun `setText submit 为真时通过可用按键通道提交`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus, observation = editableObservation)
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        val result = composite.setText("0.0", "庆余年", submit = true)

        assertTrue(result.success)
        assertTrue(accessibility.calls.contains("setText:0.0"))
        assertEquals(listOf("key:DPAD_CENTER"), shizuku.calls)
    }

    @Test
    fun `setText submit 无按键通道时返回明确错误而不是静默成功`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus.copy(available = false))
        val accessibility = FakeGateway(accessibilityStatus, observation = editableObservation)
        val composite = composite(shizuku, accessibility, { ShizukuState.NOT_RUNNING })

        val result = composite.setText("0.0", "庆余年", submit = true)

        assertFalse(result.success)
        assertTrue(result.error!!.contains("无法提交"))
    }

    @Test
    fun `受保护包观测不返回节点且后续动作全部拒绝`() = runBlocking {
        val protectedObservation = Observation(
            packageName = "com.ohmytv.agent",
            nodes = listOf(
                UiNode(nodeId = "0.0", text = "API Key", bounds = Bounds(0, 0, 100, 50)),
            ),
        )
        val shizuku = FakeGateway(shizukuReadyStatus, observation = protectedObservation)
        val accessibility = FakeGateway(accessibilityStatus, observation = protectedObservation)
        val composite = CompositeDeviceGateway(
            shizuku = shizuku,
            accessibility = accessibility,
            shizukuStateProvider = { ShizukuState.READY },
            protectedPackagesProvider = { setOf("com.ohmytv.agent") },
        )

        val observation = composite.observe()
        val tap = composite.tap(nodeId = "0.0")
        val setText = composite.setText("0.0", "x", submit = false)
        val press = composite.pressKey(Key.DPAD_CENTER)
        val swipe = composite.swipe(SwipeDirection.UP, 500L)
        val screenshot = composite.screenshot("测试")

        assertTrue(observation.error!!.contains("不允许"))
        assertTrue(observation.nodes.isEmpty())
        assertFalse(tap.success)
        assertFalse(setText.success)
        assertFalse(press.success)
        assertFalse(swipe.success)
        assertTrue(screenshot.isBlack)
        assertTrue(screenshot.error!!.contains("不允许"))
        assertTrue(shizuku.calls.none { it.startsWith("tap") || it.startsWith("key") })
    }

    @Test
    fun `离开受保护界面后动作恢复`() = runBlocking {
        val protectedObservation = Observation(packageName = "com.ohmytv.agent")
        val normalObservation = Observation(packageName = "com.huawei.himovceie")
        val shizuku = FakeGateway(shizukuReadyStatus, observation = protectedObservation)
        val accessibility = FakeGateway(accessibilityStatus, observation = protectedObservation)
        val composite = CompositeDeviceGateway(
            shizuku = shizuku,
            accessibility = accessibility,
            shizukuStateProvider = { ShizukuState.READY },
            protectedPackagesProvider = { setOf("com.ohmytv.agent") },
        )

        composite.observe()
        accessibility.observation = normalObservation
        composite.observe()
        val result = composite.pressKey(Key.BACK)

        assertTrue(result.success)
    }

    @Test
    fun `启动新应用后不再被本机保护拦住`() = runBlocking {
        val protectedObservation = Observation(packageName = "com.ohmytv.agent")
        val shizuku = FakeGateway(shizukuReadyStatus, observation = protectedObservation)
        val accessibility = FakeGateway(accessibilityStatus, observation = protectedObservation)
        val composite = CompositeDeviceGateway(
            shizuku = shizuku,
            accessibility = accessibility,
            shizukuStateProvider = { ShizukuState.READY },
            protectedPackagesProvider = { setOf("com.ohmytv.agent") },
        )

        composite.observe()
        composite.launchApp("com.gitvdemo.video")
        val result = composite.pressKey(Key.BACK)

        assertTrue(result.success)
    }

    @Test
    fun `无障碍不可用时文本输入返回明确错误`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus.copy(available = false))
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        val result = composite.setText("0.0", "庆余年", submit = false)

        assertFalse(result.success)
        assertTrue(result.error!!.contains("无障碍"))
    }

    @Test
    fun `Shizuku 可用时返回和主页仍优先无障碍而方向键走 Shizuku`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus)
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        assertTrue(composite.pressKey(Key.BACK).success)
        assertTrue(composite.pressKey(Key.HOME).success)
        assertTrue(composite.pressKey(Key.DPAD_DOWN).success)

        assertEquals(listOf("key:BACK", "key:HOME"), accessibility.calls)
        assertEquals(listOf("key:DPAD_DOWN"), shizuku.calls)
    }

    @Test
    fun `Shizuku 可用时启动应用仍优先无障碍`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus)
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        val result = composite.launchApp("com.huawei.himovceie")

        assertTrue(result.success)
        assertEquals(listOf("launch:com.huawei.himovceie"), accessibility.calls)
        assertTrue(shizuku.calls.isEmpty())
    }

    @Test
    fun `Shizuku 可用时滑动仍优先无障碍`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus)
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        val result = composite.swipe(SwipeDirection.UP, 500L)

        assertTrue(result.success)
        assertEquals(listOf("swipe:UP"), accessibility.calls)
        assertTrue(shizuku.calls.isEmpty())
    }

    @Test
    fun `降级时按键启动和滑动都路由到无障碍`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus.copy(available = false))
        val accessibility = FakeGateway(accessibilityStatus)
        val composite = composite(shizuku, accessibility, { ShizukuState.NOT_RUNNING })

        assertTrue(composite.pressKey(Key.BACK).success)
        assertTrue(composite.launchApp("com.huawei.himovceie").success)
        assertTrue(composite.swipe(SwipeDirection.UP, 500L).success)

        assertEquals(
            listOf("key:BACK", "launch:com.huawei.himovceie", "swipe:UP"),
            accessibility.calls,
        )
        assertTrue(shizuku.calls.isEmpty())
    }

    @Test
    fun `坐标点击优先无障碍并在无障碍不可用时回退 Shizuku`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus)
        val accessibility = FakeGateway(accessibilityStatus)
        val composite = composite(shizuku, accessibility, { ShizukuState.READY })

        assertTrue(composite.tap(x = 10, y = 20).success)
        assertEquals(listOf("tap:10,20"), accessibility.calls)
        assertTrue(shizuku.calls.isEmpty())

        accessibility.statusValue = accessibilityStatus.copy(available = false)
        assertTrue(composite.tap(x = 10, y = 20).success)
        assertEquals(listOf("tap:10,20"), shizuku.calls)
    }

    @Test
    fun `坐标点击在两个通道都不可用时返回明确错误`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus.copy(available = false))
        val accessibility = FakeGateway(accessibilityStatus.copy(available = false))
        val composite = composite(shizuku, accessibility, { ShizukuState.NOT_RUNNING })

        val result = composite.tap(x = 10, y = 20)

        assertFalse(result.success)
        assertTrue(result.error!!.contains("无障碍或 Shizuku"))
    }

    @Test
    fun `降级时截图和媒体状态返回结构化错误`() = runBlocking {
        val shizuku = FakeGateway(shizukuReadyStatus.copy(available = false))
        val accessibility = FakeGateway(accessibilityStatus)
        val composite = composite(shizuku, accessibility, { ShizukuState.NOT_RUNNING })

        val screenshot = composite.screenshot("测试")
        val media = composite.mediaState()

        assertNotNull(screenshot.error)
        assertTrue(screenshot.isBlack)
        assertEquals(PlaybackState.UNKNOWN, media.playbackState)
    }

    private fun composite(
        shizuku: FakeGateway,
        accessibility: FakeGateway,
        state: () -> ShizukuState,
    ) = CompositeDeviceGateway(shizuku, accessibility, state)

    private class FakeGateway(
        @Volatile var statusValue: DeviceStatus,
        @Volatile var observation: Observation = Observation(),
    ) : DeviceGateway {
        val calls = mutableListOf<String>()

        override fun status(): DeviceStatus = statusValue

        override suspend fun launchApp(packageName: String): ActionResult {
            calls += "launch:$packageName"
            return ActionResult(success = true)
        }

        override suspend fun observe(): Observation {
            calls += "observe"
            return observation
        }

        override suspend fun dumpUi(reason: String?): Observation {
            calls += "dump"
            return observation
        }

        override suspend fun tap(
            nodeId: String?,
            x: Int?,
            y: Int?,
            expectedText: String?,
            expectedResourceId: String?,
            expectedBounds: Bounds?,
            expectedObservation: Observation?,
        ): ActionResult {
            calls += if (nodeId != null) "tap:$nodeId" else "tap:$x,$y"
            return ActionResult(success = true)
        }

        override suspend fun setText(
            nodeId: String,
            text: String,
            submit: Boolean,
            expectedText: String?,
            expectedResourceId: String?,
            expectedBounds: Bounds?,
        ): ActionResult {
            calls += "setText:$nodeId"
            return ActionResult(success = true)
        }

        override suspend fun pressKey(key: Key, count: Int): ActionResult {
            calls += "key:${key.name}"
            // 无障碍通道只支持返回和主页，与真实网关能力保持一致。
            return if (statusValue.channel == DeviceChannel.ACCESSIBILITY &&
                key != Key.BACK && key != Key.HOME
            ) {
                ActionResult(success = false, error = "无障碍通道不支持按键 ${key.name}")
            } else {
                ActionResult(success = true)
            }
        }

        override suspend fun swipe(direction: SwipeDirection, durationMs: Long): ActionResult {
            calls += "swipe:${direction.name}"
            return ActionResult(success = true)
        }

        override suspend fun screenshot(reason: String): Screenshot {
            calls += "screenshot"
            return Screenshot(bytes = byteArrayOf(1), isBlack = false)
        }

        override suspend fun mediaState(): MediaState {
            calls += "media"
            return MediaState(playbackState = PlaybackState.PLAYING)
        }

        override suspend fun waitFor(ms: Long) {
            calls += "wait:$ms"
        }
    }
}
