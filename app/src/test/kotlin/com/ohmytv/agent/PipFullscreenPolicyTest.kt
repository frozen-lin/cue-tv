package com.ohmytv.agent

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class PipFullscreenPolicyTest {

    @Test
    fun `不在画中画时进入画中画`() {
        assertTrue(
            PipFullscreenPolicy.shouldEnterPip(
                isInPip = false,
                isFinishing = false,
                skipNextLeave = false,
            ),
        )
    }

    @Test
    fun `已经在画中画时不重复进入`() {
        assertFalse(
            PipFullscreenPolicy.shouldEnterPip(
                isInPip = true,
                isFinishing = false,
                skipNextLeave = false,
            ),
        )
    }

    @Test
    fun `正在结束时不再进入画中画`() {
        assertFalse(
            PipFullscreenPolicy.shouldEnterPip(
                isInPip = false,
                isFinishing = true,
                skipNextLeave = false,
            ),
        )
    }

    @Test
    fun `预期离开前台时跳过画中画`() {
        assertFalse(
            PipFullscreenPolicy.shouldEnterPip(
                isInPip = false,
                isFinishing = false,
                skipNextLeave = true,
            ),
        )
    }

    @Test
    fun `画中画中重新回到应用时重启全屏`() {
        assertTrue(
            PipFullscreenPolicy.shouldRestartForFullscreen(
                isInPip = true,
                enteredPipAt = 0L,
                lastRestartAt = 0L,
                now = 10_000L,
                restarting = false,
            ),
        )
    }

    @Test
    fun `不在画中画时不重启`() {
        assertFalse(
            PipFullscreenPolicy.shouldRestartForFullscreen(
                isInPip = false,
                enteredPipAt = 0L,
                lastRestartAt = 0L,
                now = 10_000L,
                restarting = false,
            ),
        )
    }

    @Test
    fun `刚进入画中画的宽限期内不重启`() {
        assertFalse(
            PipFullscreenPolicy.shouldRestartForFullscreen(
                isInPip = true,
                enteredPipAt = 10_000L,
                lastRestartAt = 0L,
                now = 10_000L + PipFullscreenPolicy.ENTRY_GRACE_MS - 1,
                restarting = false,
            ),
        )
    }

    @Test
    fun `超过进入宽限期后可以重启`() {
        assertTrue(
            PipFullscreenPolicy.shouldRestartForFullscreen(
                isInPip = true,
                enteredPipAt = 10_000L,
                lastRestartAt = 0L,
                now = 10_000L + PipFullscreenPolicy.ENTRY_GRACE_MS,
                restarting = false,
            ),
        )
    }

    @Test
    fun `重启进行中不重复重启`() {
        assertFalse(
            PipFullscreenPolicy.shouldRestartForFullscreen(
                isInPip = true,
                enteredPipAt = 0L,
                lastRestartAt = 0L,
                now = 10_000L,
                restarting = true,
            ),
        )
    }

    @Test
    fun `重启去抖窗口内不重复重启`() {
        assertFalse(
            PipFullscreenPolicy.shouldRestartForFullscreen(
                isInPip = true,
                enteredPipAt = 0L,
                lastRestartAt = 10_000L,
                now = 10_000L + PipFullscreenPolicy.RESTART_DEBOUNCE_MS - 1,
                restarting = false,
            ),
        )
    }

    @Test
    fun `超过重启去抖窗口后可以再次重启`() {
        assertTrue(
            PipFullscreenPolicy.shouldRestartForFullscreen(
                isInPip = true,
                enteredPipAt = 0L,
                lastRestartAt = 10_000L,
                now = 10_000L + PipFullscreenPolicy.RESTART_DEBOUNCE_MS,
                restarting = false,
            ),
        )
    }
}
