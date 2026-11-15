package com.ohmytv.core.status

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KeepAliveStrategyTest {

    @Test
    fun `保活模式枚举值固定`() {
        assertEquals(
            listOf(KeepAliveMode.PIP, KeepAliveMode.FOREGROUND_SERVICE, KeepAliveMode.NONE),
            KeepAliveMode.entries.toList(),
        )
    }

    @Test
    fun `画中画策略对应状态值 pip`() {
        assertEquals("pip", keepAliveModeValue(fixedStrategy(KeepAliveMode.PIP)))
    }

    @Test
    fun `前台服务枚举预留对应状态值`() {
        assertEquals("foreground_service", keepAliveModeValue(fixedStrategy(KeepAliveMode.FOREGROUND_SERVICE)))
    }

    @Test
    fun `未装配策略时状态值为空`() {
        assertNull(keepAliveModeValue(null))
    }

    @Test
    fun `RuntimeStatus 默认不报告保活模式`() {
        assertNull(RuntimeStatus().keepAliveMode)
    }

    private fun fixedStrategy(mode: KeepAliveMode): KeepAliveStrategy = object : KeepAliveStrategy {
        override fun mode(): KeepAliveMode = mode
    }
}
