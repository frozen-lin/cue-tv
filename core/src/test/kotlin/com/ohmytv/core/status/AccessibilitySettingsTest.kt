package com.ohmytv.core.status

import kotlin.test.Test
import kotlin.test.assertEquals

class AccessibilitySettingsTest {

    @Test
    fun `合并已启用服务并去重`() {
        assertEquals(COMPONENT, AccessibilitySettings.mergeService(null, COMPONENT))
        assertEquals(
            "com.foo/.Bar:$COMPONENT",
            AccessibilitySettings.mergeService("com.foo/.Bar", COMPONENT),
        )
        assertEquals(
            "com.foo/.Bar:$COMPONENT",
            AccessibilitySettings.mergeService("com.foo/.Bar:$COMPONENT", COMPONENT),
        )
        assertEquals(COMPONENT, AccessibilitySettings.mergeService("  :  ", COMPONENT))
    }

    private companion object {
        const val COMPONENT =
            "com.ohmytv.agent/com.ohmytv.agent.accessibility.TvAccessibilityService"
    }
}
