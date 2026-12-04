package com.ohmytv.core.device

import com.ohmytv.core.device.shell.ScreenSizeParser
import com.ohmytv.core.device.shell.ShellCommand
import com.ohmytv.core.device.shell.ShellCommandTemplates
import com.ohmytv.core.device.shell.ShellFailure
import com.ohmytv.core.device.shell.ShellResult
import com.ohmytv.core.device.shell.ShellRunner
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShizukuDeviceGatewayTest {

    private val xml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <hierarchy rotation="0">
          <node index="0" text="" resource-id="" class="android.widget.FrameLayout"
                package="com.test" content-desc="" clickable="false" focusable="false"
                focused="false" password="false" bounds="[0,0][1920,1080]">
            <node index="0" text="搜索" resource-id="com.test:id/search"
                  class="android.widget.Button" package="com.test" content-desc=""
                  clickable="true" focusable="true" focused="true" password="false"
                  bounds="[100,100][300,200]" />
          </node>
        </hierarchy>
    """.trimIndent()

    @Test
    fun `可用时状态包含完整能力与屏幕尺寸`() = runBlocking {
        val gateway = gateway { ok() }

        gateway.refreshScreenSize()
        val status = gateway.status()

        assertEquals(DeviceChannel.SHIZUKU, status.channel)
        assertTrue(status.available)
        assertEquals(ShizukuState.READY, status.shizukuState)
        assertEquals(ScreenSize(1920, 1080), status.screenSize)
        assertTrue(status.capabilities.screenshot)
        assertTrue(status.capabilities.mediaState)
        assertTrue(status.capabilities.dumpUi)
        assertTrue(status.capabilities.swipe)
        assertTrue(status.capabilities.pressKey)
        assertNull(status.activationHint)
    }

    @Test
    fun `未授权时状态不可用并带激活引导`() {
        val gateway = ShizukuDeviceGateway(
            stateProvider = { ShizukuState.UNAUTHORIZED },
            shell = RecordingShellRunner { ok() },
            screenSizeProvider = { ScreenSize(1920, 1080) },
        )

        val status = gateway.status()

        assertFalse(status.available)
        assertEquals(ShizukuState.UNAUTHORIZED, status.shizukuState)
        assertTrue(status.activationHint!!.contains("授权"))
        assertFalse(status.capabilities.pressKey)
    }

    @Test
    fun `启动应用优先使用 monkey`() = runBlocking {
        val runner = RecordingShellRunner { command ->
            if (command.name == "monkey") ok("Events injected: 1") else fail()
        }
        val gateway = gateway(runner = runner)

        val result = gateway.launchApp("com.huawei.himovceie")

        assertTrue(result.success)
        assertEquals(
            listOf("monkey"),
            runner.commands.map { it.name },
        )
        assertTrue(runner.commands.single().argv.contains("com.huawei.himovceie"))
    }

    @Test
    fun `monkey 失败时回退到 am start`() = runBlocking {
        val runner = RecordingShellRunner { command ->
            when (command.name) {
                "monkey" -> fail("Error: No activities found")
                "am" -> ok("Status: ok")
                else -> fail()
            }
        }
        val gateway = gateway(runner = runner)

        val result = gateway.launchApp("com.huawei.himovceie")

        assertTrue(result.success)
        assertEquals(listOf("monkey", "am"), runner.commands.map { it.name })
    }

    @Test
    fun `按键重复映射为多个 keycode 参数`() = runBlocking {
        val runner = RecordingShellRunner { ok() }
        val gateway = gateway(runner = runner)

        val result = gateway.pressKey(Key.DPAD_DOWN, 2)

        assertTrue(result.success)
        assertEquals(
            listOf("/system/bin/input", "keyevent", "20", "20"),
            runner.commands.single().argv,
        )
    }

    @Test
    fun `非法按键次数在模板层被拒绝`() = runBlocking {
        val runner = RecordingShellRunner { ok() }
        val gateway = gateway(runner = runner)

        val result = gateway.pressKey(Key.BACK, 0)

        assertFalse(result.success)
        assertTrue(runner.commands.isEmpty())
    }

    @Test
    fun `UI dump 使用固定文件并在读取后清理`() = runBlocking {
        val runner = RecordingShellRunner { command ->
            when (command.name) {
                "uiautomator" -> ok()
                "cat" -> ok(xml)
                "rm" -> ok()
                else -> fail()
            }
        }
        val gateway = gateway(runner = runner)

        val observation = gateway.dumpUi("测试")

        assertNull(observation.error)
        assertEquals(listOf("0.0"), observation.nodes.map { it.nodeId })
        assertEquals("搜索", observation.nodes.single().text)
        assertEquals(
            listOf("uiautomator", "cat", "rm"),
            runner.commands.map { it.name },
        )
        assertEquals(ShellCommandTemplates.UI_DUMP_PATH, runner.commands[0].argv.last())
    }

    @Test
    fun `UI dump 失败时重试一次并返回结构化错误`() = runBlocking {
        val runner = RecordingShellRunner { command ->
            when (command.name) {
                "uiautomator" -> fail("could not get idle state")
                "rm" -> ok()
                else -> fail()
            }
        }
        val gateway = gateway(runner = runner)

        val observation = gateway.dumpUi()

        assertNotNull(observation.error)
        assertTrue(observation.error!!.contains("界面"))
        assertEquals(2, runner.commands.count { it.name == "uiautomator" })
        assertEquals(2, runner.commands.count { it.name == "rm" })
    }

    @Test
    fun `截图返回 PNG 并交给黑屏检测器`() = runBlocking {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
        var detected: ByteArray? = null
        val runner = RecordingShellRunner { command ->
            when (command.name) {
                "screencap" -> ok()
                "cat" -> ShellResult(png, "", 0)
                "rm" -> ok()
                else -> fail()
            }
        }
        val gateway = ShizukuDeviceGateway(
            stateProvider = { ShizukuState.READY },
            shell = runner,
            screenSizeProvider = { ScreenSize(1920, 1080) },
            blackScreenDetector = {
                detected = it
                true
            },
        )

        val screenshot = gateway.screenshot("验证换源")

        assertNotNull(screenshot.bytes)
        assertTrue(screenshot.isBlack)
        assertNull(screenshot.error)
        assertEquals(png.toList(), detected?.toList())
        assertEquals(listOf("screencap", "cat", "rm"), runner.commands.map { it.name })
    }

    @Test
    fun `截图不是 PNG 时返回结构化错误`() = runBlocking {
        val runner = RecordingShellRunner { command ->
            when (command.name) {
                "screencap", "rm" -> ok()
                "cat" -> ok("not-a-png")
                else -> fail()
            }
        }
        val gateway = gateway(runner = runner)

        val screenshot = gateway.screenshot("测试")

        assertNull(screenshot.bytes)
        assertTrue(screenshot.error!!.contains("截图"))
    }

    @Test
    fun `媒体状态解析播放信息并合并音量`() = runBlocking {
        val dump = """
            MediaSessionRecord{bbb com.huawei.himovceie/PlayService}
                state=PlaybackState {state=3, position=12345, speed=1.0}
        """.trimIndent()
        val runner = RecordingShellRunner { ok(dump) }
        val gateway = ShizukuDeviceGateway(
            stateProvider = { ShizukuState.READY },
            shell = runner,
            screenSizeProvider = { ScreenSize(1920, 1080) },
            targetPackage = "com.huawei.himovceie",
            volumeReader = { 7 },
        )

        val media = gateway.mediaState()

        assertEquals(PlaybackState.PLAYING, media.playbackState)
        assertEquals(12_345L, media.positionMs)
        assertEquals(7, media.volume)
        assertEquals("dumpsys", runner.commands.single().name)
    }

    @Test
    fun `节点点击重新 dump 并点击节点中心`() = runBlocking {
        val runner = RecordingShellRunner { command ->
            when (command.name) {
                "uiautomator", "rm" -> ok()
                "cat" -> ok(xml)
                "input" -> ok()
                else -> fail()
            }
        }
        val gateway = gateway(runner = runner)

        val observation = gateway.dumpUi()
        val node = observation.nodes.single()
        val result = gateway.tap(
            nodeId = node.nodeId,
            expectedText = "搜索",
            expectedResourceId = "com.test:id/search",
            expectedBounds = node.bounds,
        )

        assertTrue(result.success)
        val tapCommand = runner.commands.last()
        assertEquals(listOf("/system/bin/input", "tap", "200", "150"), tapCommand.argv)
    }

    @Test
    fun `受保护界面观测返回包名且不返回节点`() = runBlocking {
        val runner = RecordingShellRunner { command ->
            when (command.name) {
                "uiautomator", "rm" -> ok()
                "cat" -> ok(xml)
                else -> fail()
            }
        }
        val gateway = ShizukuDeviceGateway(
            stateProvider = { ShizukuState.READY },
            shell = runner,
            screenSizeProvider = { ScreenSize(1920, 1080) },
            protectedPackagesProvider = { setOf("com.test") },
        )

        val observation = gateway.dumpUi()

        assertEquals("com.test", observation.packageName)
        assertNotNull(observation.error)
        assertTrue(observation.nodes.isEmpty())
    }

    @Test
    fun `启动应用后前台回退值更新为新包名`() = runBlocking {
        val runner = RecordingShellRunner { command ->
            when (command.name) {
                "uiautomator", "rm" -> ok()
                "cat" -> ok(xml)
                "monkey" -> ok("Events injected: 1")
                else -> fail()
            }
        }
        val gateway = ShizukuDeviceGateway(
            stateProvider = { ShizukuState.READY },
            shell = runner,
            screenSizeProvider = { ScreenSize(1920, 1080) },
            protectedPackagesProvider = { setOf("com.test") },
        )

        gateway.dumpUi()
        gateway.launchApp("com.other")

        assertEquals("com.other", gateway.foregroundPackage())
    }

    @Test
    fun `期望文本不匹配时拒绝过期节点`() = runBlocking {
        val runner = RecordingShellRunner { command ->
            when (command.name) {
                "uiautomator", "rm", "input" -> ok()
                "cat" -> ok(xml)
                else -> fail()
            }
        }
        val gateway = gateway(runner = runner)

        gateway.dumpUi()
        val result = gateway.tap(nodeId = "0.0", expectedText = "不存在的文本")

        assertFalse(result.success)
        assertTrue(result.error!!.contains("变化"))
        assertTrue(runner.commands.none { it.name == "input" })
    }

    @Test
    fun `坐标点击校验屏幕范围`() = runBlocking {
        val runner = RecordingShellRunner { command ->
            when (command.name) {
                "wm" -> ok("Physical size: 1920x1080")
                "input" -> ok()
                else -> fail()
            }
        }
        val gateway = gateway(runner = runner)

        assertTrue(gateway.tap(x = 960, y = 540).success)
        val rejected = gateway.tap(x = 1920, y = 540)

        assertFalse(rejected.success)
        assertTrue(rejected.error!!.contains("范围"))
        assertEquals(1, runner.commands.count { it.name == "input" })
    }

    @Test
    fun `滑动根据方向生成固定坐标`() = runBlocking {
        val runner = RecordingShellRunner { command ->
            when (command.name) {
                "wm" -> ok("Physical size: 1920x1080")
                "input" -> ok()
                else -> fail()
            }
        }
        val gateway = gateway(runner = runner)

        val result = gateway.swipe(SwipeDirection.UP, 500L)

        assertTrue(result.success)
        assertEquals(
            listOf("/system/bin/input", "swipe", "960", "810", "960", "270", "500"),
            runner.commands.last().argv,
        )
    }

    @Test
    fun `文本输入在 Shizuku 通道返回明确错误`() = runBlocking {
        val runner = RecordingShellRunner { ok() }
        val gateway = gateway(runner = runner)

        val result = gateway.setText("0.0", "庆余年", submit = false)

        assertFalse(result.success)
        assertTrue(result.error!!.contains("无障碍"))
        assertTrue(runner.commands.isEmpty())
    }

    @Test
    fun `未就绪时命令不触达 shell`() = runBlocking {
        val runner = RecordingShellRunner { ok() }
        val gateway = ShizukuDeviceGateway(
            stateProvider = { ShizukuState.BINDER_DEAD },
            shell = runner,
            screenSizeProvider = { ScreenSize(1920, 1080) },
        )

        val observation = gateway.observe()
        val action = gateway.pressKey(Key.BACK, 1)

        assertNotNull(observation.error)
        assertTrue(observation.error!!.contains("Shizuku"))
        assertFalse(action.success)
        assertTrue(runner.commands.isEmpty())
    }

    @Test
    fun `shell 超时映射为可读错误`() = runBlocking {
        val runner = RecordingShellRunner { fail(failure = ShellFailure.TIMEOUT) }
        val gateway = gateway(runner = runner)

        val result = gateway.pressKey(Key.BACK, 1)

        assertFalse(result.success)
        assertTrue(result.error!!.contains("超时"))
    }

    private fun gateway(runner: RecordingShellRunner = RecordingShellRunner { ok() }) =
        ShizukuDeviceGateway(
            stateProvider = { ShizukuState.READY },
            shell = runner,
            screenSizeProvider = {
                ScreenSizeParser.parse("Physical size: 1920x1080")
            },
            targetPackage = "com.huawei.himovceie",
        )

    private fun gateway(handler: (ShellCommand) -> ShellResult) =
        gateway(RecordingShellRunner(handler))

    private fun ok(text: String = ""): ShellResult =
        ShellResult(stdout = text.toByteArray(), stderr = "", exitCode = 0)

    private fun fail(
        stdout: String = "",
        failure: ShellFailure = ShellFailure.UNKNOWN,
    ): ShellResult = ShellResult(
        stdout = stdout.toByteArray(),
        stderr = "",
        exitCode = 1,
        failure = failure,
        message = failure.name,
    )

    private class RecordingShellRunner(
        private val handler: (ShellCommand) -> ShellResult,
    ) : ShellRunner {
        val commands = mutableListOf<ShellCommand>()

        override suspend fun run(
            command: ShellCommand,
            timeoutMs: Long,
            maxOutputBytes: Int,
        ): ShellResult {
            commands += command
            return handler(command)
        }
    }
}
