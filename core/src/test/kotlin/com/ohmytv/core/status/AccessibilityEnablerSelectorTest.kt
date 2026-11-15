package com.ohmytv.core.status

import com.ohmytv.core.device.ShizukuState
import kotlin.test.Test
import kotlin.test.assertSame

class AccessibilityEnablerSelectorTest {

    private val direct = FakeEnabler()
    private val shizuku = FakeEnabler()
    private val manual = FakeEnabler()

    @Test
    fun `已授权直接写入时优先选择 direct`() {
        val selected = select(canWrite = true, shizukuState = ShizukuState.READY)

        assertSame(direct, selected)
    }

    @Test
    fun `未授权但 Shizuku 就绪时选择 shizuku`() {
        val selected = select(canWrite = false, shizukuState = ShizukuState.READY)

        assertSame(shizuku, selected)
    }

    @Test
    fun `未授权且 Shizuku 不可用时选择 manual`() {
        val selected = select(canWrite = false, shizukuState = ShizukuState.NOT_RUNNING)

        assertSame(manual, selected)
    }

    @Test
    fun `Shizuku 未授权或未安装都退回 manual`() {
        assertSame(manual, select(canWrite = false, shizukuState = ShizukuState.UNAUTHORIZED))
        assertSame(manual, select(canWrite = false, shizukuState = ShizukuState.NOT_INSTALLED))
        assertSame(manual, select(canWrite = false, shizukuState = ShizukuState.BINDER_DEAD))
        assertSame(manual, select(canWrite = false, shizukuState = ShizukuState.UNSUPPORTED))
        assertSame(manual, select(canWrite = false, shizukuState = ShizukuState.DETECTING))
    }

    private fun select(canWrite: Boolean, shizukuState: ShizukuState): AccessibilityEnabler =
        AccessibilityEnablerSelector.select(
            canWrite = canWrite,
            shizukuState = shizukuState,
            direct = direct,
            shizuku = shizuku,
            manual = manual,
        )

    private class FakeEnabler : AccessibilityEnabler {
        override suspend fun enable(): AccessibilityEnableResult =
            AccessibilityEnableResult.Success("fake")
    }
}
