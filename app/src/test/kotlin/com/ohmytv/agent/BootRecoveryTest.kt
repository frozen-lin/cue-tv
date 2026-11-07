package com.ohmytv.agent

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BootRecoveryTest {

    @Test
    fun `只在 BOOT_COMPLETED 时启动前台服务`() {
        assertTrue(BootRecovery.shouldStartService(BootRecovery.ACTION_BOOT_COMPLETED))
        assertTrue(
            BootRecovery.shouldStartService("android.intent.action.BOOT_COMPLETED"),
        )
    }

    @Test
    fun `其他广播和空 action 不启动服务`() {
        assertFalse(BootRecovery.shouldStartService(null))
        assertFalse(BootRecovery.shouldStartService("android.intent.action.USER_PRESENT"))
        assertFalse(BootRecovery.shouldStartService("com.ohmytv.agent.CUSTOM"))
    }
}
