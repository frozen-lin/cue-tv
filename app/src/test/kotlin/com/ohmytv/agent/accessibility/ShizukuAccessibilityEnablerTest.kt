package com.ohmytv.agent.accessibility

import com.ohmytv.core.device.shell.ShellRunner
import com.ohmytv.core.status.AccessibilityEnableResult
import com.ohmytv.core.status.AccessibilitySettings
import com.ohmytv.testkit.FakeClock
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShizukuAccessibilityEnablerTest {

    private val component =
        "com.ohmytv.agent/com.ohmytv.agent.accessibility.TvAccessibilityService"

    @Test
    fun `经 Shizuku 写入安全设置并返回 shizuku`() = runBlocking {
        val shell = RecordingShellRunner { textResult("com.foo/.Bar") }
        val enabler = enabler(shell = shell, connected = true)

        val result = enabler.enable()

        assertTrue(result is AccessibilityEnableResult.Success)
        assertEquals("shizuku", result.method)
        assertEquals(
            listOf("settings", "settings", "settings"),
            shell.commands.map { it.name },
        )
        assertTrue(
            shell.commands[1].argv.contains("com.foo/.Bar:$component"),
        )
        assertTrue(
            shell.commands[2].argv.contains(AccessibilitySettings.ACCESSIBILITY_ENABLED_KEY),
        )
    }

    @Test
    fun `写入服务列表失败时返回失败原因`() = runBlocking {
        val shell = RecordingShellRunner { failedResult("权限不足") }
        val enabler = enabler(shell = shell, connected = true)

        val result = enabler.enable()

        assertTrue(result is AccessibilityEnableResult.Failure)
        assertTrue(result.message.contains("权限不足"))
    }

    @Test
    fun `写入后服务未连接返回失败`() = runBlocking {
        val enabler = enabler(shell = RecordingShellRunner { textResult("") }, connected = false)

        val result = enabler.enable()

        assertTrue(result is AccessibilityEnableResult.Failure)
        assertTrue(result.message.contains("未在"))
    }

    private fun enabler(shell: ShellRunner, connected: Boolean): ShizukuAccessibilityEnabler {
        val clock = FakeClock()
        return ShizukuAccessibilityEnabler(
            componentName = component,
            shellRunner = shell,
            serviceConnectedProvider = { connected },
            sleep = { clock.sleep(it) },
            clock = { clock.nowMillis() },
            maxWaitMillis = 1_000L,
        )
    }
}
