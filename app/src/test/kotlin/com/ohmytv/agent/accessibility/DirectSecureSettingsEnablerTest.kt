package com.ohmytv.agent.accessibility

import com.ohmytv.core.status.AccessibilityEnableResult
import com.ohmytv.core.status.AccessibilitySettings
import com.ohmytv.core.status.SecureSettings
import com.ohmytv.testkit.FakeClock
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DirectSecureSettingsEnablerTest {

    private val component =
        "com.ohmytv.agent/com.ohmytv.agent.accessibility.TvAccessibilityService"

    @Test
    fun `写入安全设置并返回 direct`() = runBlocking {
        val secure = FakeSecureSettings(canWrite = true)
        val enabler = enabler(secure = secure, connected = true)

        val result = enabler.enable()

        assertTrue(result is AccessibilityEnableResult.Success)
        assertEquals("direct", result.method)
        assertEquals(component, secure.writes[AccessibilitySettings.ENABLED_SERVICES_KEY])
        assertEquals("1", secure.writes[AccessibilitySettings.ACCESSIBILITY_ENABLED_KEY])
    }

    @Test
    fun `写入时合并已有服务`() = runBlocking {
        val secure = FakeSecureSettings(canWrite = true)
        secure.existing = "com.foo/.Bar"
        val enabler = enabler(secure = secure, connected = true)

        enabler.enable()

        assertEquals(
            "com.foo/.Bar:$component",
            secure.writes[AccessibilitySettings.ENABLED_SERVICES_KEY],
        )
    }

    @Test
    fun `写入失败时返回失败`() = runBlocking {
        val enabler = enabler(
            secure = FakeSecureSettings(canWrite = true, writeSucceeds = false),
            connected = true,
        )

        val result = enabler.enable()

        assertTrue(result is AccessibilityEnableResult.Failure)
        assertTrue(result.message.contains("WRITE_SECURE_SETTINGS"))
    }

    @Test
    fun `写入后服务未连接返回失败`() = runBlocking {
        val enabler = enabler(secure = FakeSecureSettings(canWrite = true), connected = false)

        val result = enabler.enable()

        assertTrue(result is AccessibilityEnableResult.Failure)
        assertTrue(result.message.contains("未在"))
    }

    private fun enabler(secure: SecureSettings, connected: Boolean): DirectSecureSettingsEnabler {
        val clock = FakeClock()
        return DirectSecureSettingsEnabler(
            componentName = component,
            secureSettings = secure,
            serviceConnectedProvider = { connected },
            sleep = { clock.sleep(it) },
            clock = { clock.nowMillis() },
            maxWaitMillis = 1_000L,
        )
    }
}
