package com.ohmytv.core.status

import com.ohmytv.core.device.ShizukuState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

/**
 * 每次调用都按当前 canWrite 与 Shizuku 状态重新选择实现。
 *
 * 装配时一次性选择会在 adb 授权或 Shizuku 就绪后仍命中 manual，导致「一键开启」重试无效。
 */
class SelectingAccessibilityEnablerTest {

    @Test
    fun `canWrite 由 false 变 true 后下一次 enable 选择 direct`() = runTest {
        var canWrite = false
        val recorder = Recorder()
        val enabler = enabler(
            canWriteProvider = { canWrite },
            shizukuStateProvider = { ShizukuState.NOT_RUNNING },
            recorder = recorder,
        )

        enabler.enable()
        assertEquals(listOf("manual"), recorder.calls)

        canWrite = true
        enabler.enable()
        assertEquals(listOf("manual", "direct"), recorder.calls)
    }

    @Test
    fun `Shizuku 由未就绪变 READY 后下一次 enable 选择 shizuku`() = runTest {
        var state = ShizukuState.NOT_RUNNING
        val recorder = Recorder()
        val enabler = enabler(
            canWriteProvider = { false },
            shizukuStateProvider = { state },
            recorder = recorder,
        )

        enabler.enable()
        assertEquals(listOf("manual"), recorder.calls)

        state = ShizukuState.READY
        enabler.enable()
        assertEquals(listOf("manual", "shizuku"), recorder.calls)
    }

    @Test
    fun `条件未满足时选择 manual`() = runTest {
        val recorder = Recorder()
        val enabler = enabler(
            canWriteProvider = { false },
            shizukuStateProvider = { ShizukuState.UNAUTHORIZED },
            recorder = recorder,
        )

        enabler.enable()

        assertEquals(listOf("manual"), recorder.calls)
    }

    private fun enabler(
        canWriteProvider: () -> Boolean,
        shizukuStateProvider: () -> ShizukuState,
        recorder: Recorder,
    ): SelectingAccessibilityEnabler = SelectingAccessibilityEnabler(
        canWriteProvider = canWriteProvider,
        shizukuStateProvider = shizukuStateProvider,
        direct = recorder.enabler("direct"),
        shizuku = recorder.enabler("shizuku"),
        manual = recorder.enabler("manual"),
    )

    private class Recorder {
        val calls = mutableListOf<String>()

        fun enabler(method: String): AccessibilityEnabler = object : AccessibilityEnabler {
            override suspend fun enable(): AccessibilityEnableResult {
                calls.add(method)
                return AccessibilityEnableResult.Success(method)
            }
        }
    }
}
