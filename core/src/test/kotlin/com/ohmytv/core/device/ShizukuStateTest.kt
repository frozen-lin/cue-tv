package com.ohmytv.core.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShizukuStateTest {

    @Test
    fun `未安装时返回未安装状态`() {
        val state = ShizukuStateResolver.resolve(
            installed = false,
            binderAlive = false,
            permissionGranted = false,
            binderDead = false,
        )

        assertEquals(ShizukuState.NOT_INSTALLED, state)
    }

    @Test
    fun `已安装但没有 binder 时返回未运行`() {
        val state = ShizukuStateResolver.resolve(
            installed = true,
            binderAlive = false,
            permissionGranted = false,
            binderDead = false,
        )

        assertEquals(ShizukuState.NOT_RUNNING, state)
    }

    @Test
    fun `binder 可用但未授权时返回未授权`() {
        val state = ShizukuStateResolver.resolve(
            installed = true,
            binderAlive = true,
            permissionGranted = false,
            binderDead = false,
        )

        assertEquals(ShizukuState.UNAUTHORIZED, state)
    }

    @Test
    fun `binder 可用且已授权时返回可用`() {
        val state = ShizukuStateResolver.resolve(
            installed = true,
            binderAlive = true,
            permissionGranted = true,
            binderDead = false,
        )

        assertEquals(ShizukuState.READY, state)
    }

    @Test
    fun `binder 断开后返回 binder 断开`() {
        val state = ShizukuStateResolver.resolve(
            installed = true,
            binderAlive = false,
            permissionGranted = true,
            binderDead = true,
        )

        assertEquals(ShizukuState.BINDER_DEAD, state)
    }

    @Test
    fun `重新收到 binder 时以存活状态为准`() {
        val state = ShizukuStateResolver.resolve(
            installed = true,
            binderAlive = true,
            permissionGranted = true,
            binderDead = true,
        )

        assertEquals(ShizukuState.READY, state)
    }

    @Test
    fun `系统不支持时优先返回不支持`() {
        val state = ShizukuStateResolver.resolve(
            installed = true,
            binderAlive = true,
            permissionGranted = true,
            binderDead = false,
            unsupported = true,
        )

        assertEquals(ShizukuState.UNSUPPORTED, state)
    }

    @Test
    fun `状态文案覆盖五种主要状态`() {
        assertEquals("未安装", ShizukuGuidance.label(ShizukuState.NOT_INSTALLED))
        assertEquals("未运行", ShizukuGuidance.label(ShizukuState.NOT_RUNNING))
        assertEquals("未授权", ShizukuGuidance.label(ShizukuState.UNAUTHORIZED))
        assertEquals("可用", ShizukuGuidance.label(ShizukuState.READY))
        assertEquals("连接已断开", ShizukuGuidance.label(ShizukuState.BINDER_DEAD))
        assertTrue(ShizukuState.READY.isReady())
        assertFalse(ShizukuState.UNAUTHORIZED.isReady())
    }

    @Test
    fun `激活引导包含 ADB 连接和 libshizuku 启动路径`() {
        val hint = ShizukuGuidance.activationHint(ShizukuState.NOT_RUNNING)

        assertTrue(hint!!.contains("adb connect"))
        assertTrue(hint.contains("pm path moe.shizuku.privileged.api"))
        assertTrue(hint.contains("libshizuku.so"))
        assertFalse(hint.contains("start.sh"))
        assertNull(ShizukuGuidance.activationHint(ShizukuState.READY))
    }
}
