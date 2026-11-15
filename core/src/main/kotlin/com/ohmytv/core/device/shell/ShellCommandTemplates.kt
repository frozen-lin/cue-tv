package com.ohmytv.core.device.shell

import com.ohmytv.core.device.Key
import com.ohmytv.core.status.AccessibilitySettings

/**
 * 固定命令模板。
 *
 * 所有参数在进入 argv 前都已校验；不提供拼接任意 shell 的入口。
 */
object ShellCommandTemplates {
    const val UI_DUMP_PATH: String = "/data/local/tmp/tvagent_ui.xml"
    const val SCREENSHOT_PATH: String = "/data/local/tmp/tvagent_screen.png"

    private val PACKAGE_NAME = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

    fun launchApp(packageName: String): ShellCommand {
        requireValidPackage(packageName)
        return ShellCommand(
            listOf(
                "/system/bin/monkey",
                "-p",
                packageName,
                "-c",
                "android.intent.category.LEANBACK_LAUNCHER",
                "1",
            ),
        )
    }

    fun startActivity(packageName: String): ShellCommand {
        requireValidPackage(packageName)
        return ShellCommand(
            listOf(
                "/system/bin/am",
                "start",
                "-W",
                "-a",
                "android.intent.action.MAIN",
                "-c",
                "android.intent.category.LEANBACK_LAUNCHER",
                "-p",
                packageName,
            ),
        )
    }

    fun keyEvent(key: Key, count: Int = 1): ShellCommand {
        require(count in 1..10) { "按键次数必须在 1..10 之间" }
        val code = keyCode(key).toString()
        return ShellCommand(listOf("/system/bin/input", "keyevent") + List(count) { code })
    }

    fun keyCode(key: Key): Int = when (key) {
        Key.DPAD_UP -> 19
        Key.DPAD_DOWN -> 20
        Key.DPAD_LEFT -> 21
        Key.DPAD_RIGHT -> 22
        Key.DPAD_CENTER -> 23
        Key.BACK -> 4
        Key.HOME -> 3
        Key.MEDIA_PLAY_PAUSE -> 85
        Key.VOLUME_UP -> 24
        Key.VOLUME_DOWN -> 25
        Key.MEDIA_FAST_FORWARD -> 90
    }

    fun dumpUiToFile(): ShellCommand = ShellCommand(listOf("/system/bin/uiautomator", "dump", UI_DUMP_PATH))

    fun readUiDump(): ShellCommand = ShellCommand(listOf("/system/bin/cat", UI_DUMP_PATH))

    fun removeUiDump(): ShellCommand = ShellCommand(listOf("/system/bin/rm", "-f", UI_DUMP_PATH))

    fun screenshotToFile(): ShellCommand = ShellCommand(listOf("/system/bin/screencap", "-p", SCREENSHOT_PATH))

    fun readScreenshot(): ShellCommand = ShellCommand(listOf("/system/bin/cat", SCREENSHOT_PATH))

    fun removeScreenshot(): ShellCommand = ShellCommand(listOf("/system/bin/rm", "-f", SCREENSHOT_PATH))

    fun mediaSessionDump(): ShellCommand = ShellCommand(listOf("/system/bin/dumpsys", "media_session"))

    /** 读取无障碍相关安全设置项；键名白名单限制，避免任意写入。 */
    fun getSecureSetting(key: String): ShellCommand {
        requireSecureKey(key)
        return ShellCommand(listOf("/system/bin/settings", "get", "secure", key))
    }

    /** 写入无障碍相关安全设置项；键名白名单限制，避免任意写入。 */
    fun putSecureSetting(key: String, value: String): ShellCommand {
        requireSecureKey(key)
        return ShellCommand(listOf("/system/bin/settings", "put", "secure", key, value))
    }

    private fun requireSecureKey(key: String) {
        require(
            key == AccessibilitySettings.ENABLED_SERVICES_KEY ||
                key == AccessibilitySettings.ACCESSIBILITY_ENABLED_KEY,
        ) { "不支持的设置项" }
    }

    fun screenSize(): ShellCommand = ShellCommand(listOf("/system/bin/wm", "size"))

    /** 轻量读取前台应用；比完整 UI dump 快，也不受受保护界面限制。 */
    fun foregroundPackage(): ShellCommand = ShellCommand(
        listOf("/system/bin/dumpsys", "activity", "activities"),
    )

    fun tap(x: Int, y: Int): ShellCommand {
        require(x >= 0 && y >= 0) { "坐标不能为负数" }
        return ShellCommand(listOf("/system/bin/input", "tap", x.toString(), y.toString()))
    }

    fun swipe(
        fromX: Int,
        fromY: Int,
        toX: Int,
        toY: Int,
        durationMs: Long,
    ): ShellCommand {
        require(fromX >= 0 && fromY >= 0 && toX >= 0 && toY >= 0) { "坐标不能为负数" }
        require(durationMs in 100L..2_000L) { "滑动时长必须在 100..2000 毫秒之间" }
        return ShellCommand(
            listOf(
                "/system/bin/input",
                "swipe",
                fromX.toString(),
                fromY.toString(),
                toX.toString(),
                toY.toString(),
                durationMs.toString(),
            ),
        )
    }

    internal fun isValidPackageName(packageName: String): Boolean = PACKAGE_NAME.matches(packageName)

    private fun requireValidPackage(packageName: String) {
        require(isValidPackageName(packageName)) { "包名格式不正确" }
    }
}
