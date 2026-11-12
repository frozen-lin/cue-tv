package com.ohmytv.agent.accessibility

import com.ohmytv.core.device.ShizukuState
import com.ohmytv.core.device.shell.ShellCommand
import com.ohmytv.core.device.shell.ShellResult
import com.ohmytv.core.device.shell.ShellRunner
import com.ohmytv.core.status.AccessibilityEnableResult
import com.ohmytv.core.status.SecureSettings
import com.ohmytv.testkit.FakeClock
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsAccessibilityEnablerTest {

    private val component =
        "com.ohmytv.agent/com.ohmytv.agent.accessibility.TvAccessibilityService"

    @Test
    fun `已授权时直接写入安全设置`() = runBlocking {
        val secure = FakeSecureSettings(canWrite = true)
        val enabler = enabler(secure = secure, shizuku = ShizukuState.NOT_RUNNING, connected = true)

        val result = enabler.enable()

        assertTrue(result is AccessibilityEnableResult.Success)
        assertEquals("direct", result.method)
        assertEquals(component, secure.writes["enabled_accessibility_services"])
        assertEquals("1", secure.writes["accessibility_enabled"])
    }

    @Test
    fun `直接写入合并已有服务`() = runBlocking {
        val secure = FakeSecureSettings(canWrite = true)
        secure.existing = "com.foo/.Bar"
        val enabler = enabler(secure = secure, shizuku = ShizukuState.NOT_RUNNING, connected = true)

        enabler.enable()

        assertEquals(
            "com.foo/.Bar:$component",
            secure.writes["enabled_accessibility_services"],
        )
    }

    @Test
    fun `直接写入失败时返回失败`() = runBlocking {
        val secure = FakeSecureSettings(canWrite = true, writeSucceeds = false)
        val enabler = enabler(secure = secure, shizuku = ShizukuState.NOT_RUNNING, connected = true)

        val result = enabler.enable()

        assertTrue(result is AccessibilityEnableResult.Failure)
    }

    @Test
    fun `未授权时回退 Shizuku`() = runBlocking {
        val shell = RecordingShellRunner { ok("com.foo/.Bar") }
        val enabler = enabler(
            secure = FakeSecureSettings(canWrite = false),
            shell = shell,
            shizuku = ShizukuState.READY,
            connected = true,
        )

        val result = enabler.enable()

        assertTrue(result is AccessibilityEnableResult.Success)
        assertEquals("shizuku", result.method)
        assertEquals(
            listOf("settings", "settings", "settings"),
            shell.commands.map { it.name },
        )
        assertTrue(shell.commands[1].argv.contains("com.foo/.Bar:$component"))
        assertTrue(shell.commands[2].argv.contains("accessibility_enabled"))
    }

    @Test
    fun `未授权且 Shizuku 不可用时给出授权引导`() = runBlocking {
        val enabler = enabler(
            secure = FakeSecureSettings(canWrite = false),
            shizuku = ShizukuState.NOT_RUNNING,
            connected = false,
        )

        val result = enabler.enable()

        assertTrue(result is AccessibilityEnableResult.Failure)
        assertTrue(result.message.contains("pm grant"))
        assertTrue(result.message.contains("com.ohmytv.agent"))
    }

    @Test
    fun `写入后服务未连接返回失败`() = runBlocking {
        val enabler = enabler(
            secure = FakeSecureSettings(canWrite = true),
            shizuku = ShizukuState.NOT_RUNNING,
            connected = false,
        )

        val result = enabler.enable()

        assertTrue(result is AccessibilityEnableResult.Failure)
        assertTrue(result.message.contains("未在"))
    }

    private fun enabler(
        secure: SecureSettings,
        shell: ShellRunner = RecordingShellRunner { ok("") },
        shizuku: ShizukuState,
        connected: Boolean,
    ): SettingsAccessibilityEnabler {
        val clock = FakeClock()
        return SettingsAccessibilityEnabler(
            componentName = component,
            secureSettings = secure,
            shellRunner = shell,
            shizukuStateProvider = { shizuku },
            serviceConnectedProvider = { connected },
            sleep = { clock.sleep(it) },
            clock = { clock.nowMillis() },
            maxWaitMillis = 1_000L,
        )
    }

    private fun ok(text: String): ShellResult = ShellResult(
        stdout = text.toByteArray(),
        stderr = "",
        exitCode = 0,
    )

    private class FakeSecureSettings(
        private val canWrite: Boolean,
        private val writeSucceeds: Boolean = true,
    ) : SecureSettings {
        var existing: String? = null
        val writes = mutableMapOf<String, String>()

        override fun canWrite(): Boolean = canWrite

        override fun read(key: String): String? = existing

        override fun write(key: String, value: String): Boolean {
            if (!writeSucceeds) {
                return false
            }
            writes[key] = value
            return true
        }
    }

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
