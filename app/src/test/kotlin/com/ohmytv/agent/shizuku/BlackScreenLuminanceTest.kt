package com.ohmytv.agent.shizuku

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BlackScreenLuminanceTest {

    @Test
    fun `全黑像素平均亮度为零`() {
        val luminance = averageLuminance(width = 64, height = 64) { _, _ -> 0xFF000000.toInt() }

        assertEquals(0.0, luminance)
    }

    @Test
    fun `全白像素平均亮度接近最大值`() {
        val luminance = averageLuminance(width = 64, height = 64) { _, _ -> 0xFFFFFFFF.toInt() }

        assertTrue(luminance > 250.0)
    }

    @Test
    fun `按权重计算红绿蓝亮度`() {
        val red = averageLuminance(1, 1) { _, _ -> 0xFFFF0000.toInt() }
        val green = averageLuminance(1, 1) { _, _ -> 0xFF00FF00.toInt() }
        val blue = averageLuminance(1, 1) { _, _ -> 0xFF0000FF.toInt() }

        assertEquals(0.299 * 255, red, 0.01)
        assertEquals(0.587 * 255, green, 0.01)
        assertEquals(0.114 * 255, blue, 0.01)
    }

    @Test
    fun `非法尺寸返回零亮度`() {
        assertEquals(0.0, averageLuminance(0, 10) { _, _ -> 0xFFFFFFFF.toInt() })
        assertEquals(0.0, averageLuminance(10, 0) { _, _ -> 0xFFFFFFFF.toInt() })
    }

    @Test
    fun `大图按采样步长遍历且不会越界`() {
        var visits = 0
        val luminance = averageLuminance(320, 240) { _, _ ->
            visits += 1
            0xFF808080.toInt()
        }

        assertTrue(luminance > 120.0 && luminance < 130.0)
        assertTrue(visits in 1..(320 * 240))
    }
}
