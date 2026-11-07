package com.ohmytv.agent.shizuku

import android.graphics.Bitmap
import android.graphics.BitmapFactory

/**
 * 采样判断截图是否接近全黑。
 *
 * Surface 渲染的视频源在截图中会变黑，这里只用于换源判断，不尝试绕过 DRM。
 */
class BitmapBlackScreenDetector(
    private val sampleSize: Int = 8,
    private val threshold: Double = 16.0,
) {
    fun isBlack(bytes: ByteArray): Boolean {
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bitmap = runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }.getOrNull() ?: return false
        return try {
            averageLuminance(bitmap.width, bitmap.height) { x, y -> bitmap.getPixel(x, y) } < threshold
        } finally {
            bitmap.recycle()
        }
    }
}

/**
 * 纯像素采样逻辑，便于 JVM 测试；[pixelAt] 返回 ARGB 像素。
 */
internal fun averageLuminance(
    width: Int,
    height: Int,
    pixelAt: (Int, Int) -> Int,
): Double {
    if (width <= 0 || height <= 0) {
        return 0.0
    }
    val stepX = maxOf(1, width / SAMPLES_PER_AXIS)
    val stepY = maxOf(1, height / SAMPLES_PER_AXIS)
    var total = 0.0
    var count = 0
    var y = 0
    while (y < height) {
        var x = 0
        while (x < width) {
            val pixel = pixelAt(x, y)
            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF
            total += 0.299 * red + 0.587 * green + 0.114 * blue
            count += 1
            x += stepX
        }
        y += stepY
    }
    return if (count == 0) 0.0 else total / count
}

private const val SAMPLES_PER_AXIS = 32
