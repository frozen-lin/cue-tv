package com.ohmytv.agent.accessibility

import com.ohmytv.core.status.AccessibilityEnableResult
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

class ManualGuidanceEnablerTest {

    private val component =
        "com.ohmytv.agent/com.ohmytv.agent.accessibility.TvAccessibilityService"

    @Test
    fun `返回失败与 adb 授权指引`() = runBlocking {
        val enabler = ManualGuidanceEnabler(componentName = component)

        val result = enabler.enable()

        assertTrue(result is AccessibilityEnableResult.Failure)
        assertTrue(result.message.contains("pm grant"))
        assertTrue(result.message.contains("com.ohmytv.agent"))
        assertTrue(result.message.contains("android.permission.WRITE_SECURE_SETTINGS"))
    }
}
