package com.ohmytv.core.device.shell

import com.ohmytv.core.device.ScreenSize

/** 解析 `wm size` 输出，优先使用 Override size。 */
object ScreenSizeParser {
    private val OVERRIDE = Regex("Override size:\\s*(\\d+)x(\\d+)")
    private val PHYSICAL = Regex("Physical size:\\s*(\\d+)x(\\d+)")

    fun parse(output: String): ScreenSize? {
        val match = OVERRIDE.find(output) ?: PHYSICAL.find(output) ?: return null
        val width = match.groupValues[1].toIntOrNull() ?: return null
        val height = match.groupValues[2].toIntOrNull() ?: return null
        if (width <= 0 || height <= 0) {
            return null
        }
        return ScreenSize(width, height)
    }
}
