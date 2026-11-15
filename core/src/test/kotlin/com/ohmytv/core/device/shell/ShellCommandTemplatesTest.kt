package com.ohmytv.core.device.shell

import com.ohmytv.core.device.Key
import com.ohmytv.core.device.ScreenSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShellCommandTemplatesTest {

    @Test
    fun `启动应用使用固定 monkey 模板`() {
        val command = ShellCommandTemplates.launchApp("com.huawei.himovceie")

        assertEquals(
            listOf(
                "/system/bin/monkey",
                "-p",
                "com.huawei.himovceie",
                "-c",
                "android.intent.category.LEANBACK_LAUNCHER",
                "1",
            ),
            command.argv,
        )
    }

    @Test
    fun `非法包名被拒绝`() {
        listOf(
            "",
            "com.example; rm -rf /",
            "com.example && reboot",
            "com.example\$(reboot)",
            "com",
            "../com.example",
        ).forEach { invalid ->
            assertFailsWith<IllegalArgumentException>("应拒绝包名：$invalid") {
                ShellCommandTemplates.launchApp(invalid)
            }
        }
    }

    @Test
    fun `启动 Activity 兜底使用固定参数`() {
        val command = ShellCommandTemplates.startActivity("com.huawei.himovceie")

        assertEquals(
            listOf(
                "/system/bin/am",
                "start",
                "-W",
                "-a",
                "android.intent.action.MAIN",
                "-c",
                "android.intent.category.LEANBACK_LAUNCHER",
                "-p",
                "com.huawei.himovceie",
            ),
            command.argv,
        )
    }

    @Test
    fun `按键映射到固定 keycode 并按次数重复`() {
        assertEquals(19, ShellCommandTemplates.keyCode(Key.DPAD_UP))
        assertEquals(20, ShellCommandTemplates.keyCode(Key.DPAD_DOWN))
        assertEquals(21, ShellCommandTemplates.keyCode(Key.DPAD_LEFT))
        assertEquals(22, ShellCommandTemplates.keyCode(Key.DPAD_RIGHT))
        assertEquals(23, ShellCommandTemplates.keyCode(Key.DPAD_CENTER))
        assertEquals(4, ShellCommandTemplates.keyCode(Key.BACK))
        assertEquals(3, ShellCommandTemplates.keyCode(Key.HOME))
        assertEquals(85, ShellCommandTemplates.keyCode(Key.MEDIA_PLAY_PAUSE))
        assertEquals(24, ShellCommandTemplates.keyCode(Key.VOLUME_UP))
        assertEquals(25, ShellCommandTemplates.keyCode(Key.VOLUME_DOWN))
        assertEquals(90, ShellCommandTemplates.keyCode(Key.MEDIA_FAST_FORWARD))

        assertEquals(
            listOf("/system/bin/input", "keyevent", "20", "20", "20"),
            ShellCommandTemplates.keyEvent(Key.DPAD_DOWN, 3).argv,
        )
    }

    @Test
    fun `按键次数只允许一到十`() {
        assertFailsWith<IllegalArgumentException> { ShellCommandTemplates.keyEvent(Key.BACK, 0) }
        assertFailsWith<IllegalArgumentException> { ShellCommandTemplates.keyEvent(Key.BACK, 11) }
        assertTrue(ShellCommandTemplates.keyEvent(Key.BACK, 10).argv.size > 3)
    }

    @Test
    fun `点击坐标只允许非负数字`() {
        assertEquals(
            listOf("/system/bin/input", "tap", "960", "540"),
            ShellCommandTemplates.tap(960, 540).argv,
        )
        assertFailsWith<IllegalArgumentException> { ShellCommandTemplates.tap(-1, 540) }
        assertFailsWith<IllegalArgumentException> { ShellCommandTemplates.tap(960, -1) }
    }

    @Test
    fun `滑动时长限制在一百到两千毫秒`() {
        assertEquals(
            listOf("/system/bin/input", "swipe", "960", "800", "960", "300", "500"),
            ShellCommandTemplates.swipe(960, 800, 960, 300, 500L).argv,
        )
        assertFailsWith<IllegalArgumentException> {
            ShellCommandTemplates.swipe(960, 800, 960, 300, 99L)
        }
        assertFailsWith<IllegalArgumentException> {
            ShellCommandTemplates.swipe(960, 800, 960, 300, 2_001L)
        }
    }

    @Test
    fun `固定命令都使用绝对路径且不经过 sh`() {
        val commands = listOf(
            ShellCommandTemplates.dumpUiToFile(),
            ShellCommandTemplates.readUiDump(),
            ShellCommandTemplates.removeUiDump(),
            ShellCommandTemplates.screenshotToFile(),
            ShellCommandTemplates.readScreenshot(),
            ShellCommandTemplates.removeScreenshot(),
            ShellCommandTemplates.mediaSessionDump(),
            ShellCommandTemplates.screenSize(),
        )

        commands.forEach { command ->
            assertTrue(command.argv.first().startsWith("/system/bin/"))
            assertFalse(command.argv.any { it == "sh" || it == "-c" })
        }
    }

    @Test
    fun `安全设置命令使用固定键名白名单`() {
        assertEquals(
            listOf("/system/bin/settings", "get", "secure", "enabled_accessibility_services"),
            ShellCommandTemplates.getSecureSetting("enabled_accessibility_services").argv,
        )
        assertEquals(
            listOf("/system/bin/settings", "put", "secure", "accessibility_enabled", "1"),
            ShellCommandTemplates.putSecureSetting("accessibility_enabled", "1").argv,
        )
        assertFailsWith<IllegalArgumentException> {
            ShellCommandTemplates.putSecureSetting("adb_enabled", "1")
        }
    }

    @Test
    fun `屏幕尺寸优先使用 Override size`() {
        assertEquals(
            ScreenSize(1920, 1080),
            ScreenSizeParser.parse("Physical size: 1920x1080"),
        )
        assertEquals(
            ScreenSize(1280, 720),
            ScreenSizeParser.parse("Physical size: 1920x1080\nOverride size: 1280x720"),
        )
        assertNull(ScreenSizeParser.parse("error: no display"))
        assertNull(ScreenSizeParser.parse(""))
    }
}
