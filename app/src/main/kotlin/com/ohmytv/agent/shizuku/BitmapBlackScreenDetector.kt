package com.ohmytv.agent.shizuku

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color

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
            averageLuminance(bitmap) < threshold
        } finally {
            bitmap.recycle()
        }
    }

    private fun averageLuminance(bitmap: Bitmap): Double {
        if (bitmap.width <= 0 || bitmap.height <= 0) {
            return 0.0
        }
        val stepX = maxOf(1, bitmap.width / SAMPLES_PER_AXIS)
        val stepY = maxOf(1, bitmap.height / SAMPLES_PER_AXIS)
        var total = 0.0
        var count = 0
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                total += 0.299 * Color.red(pixel) + 0.587 * Color.green(pixel) + 0.114 * Color.blue(pixel)
                count += 1
                x += stepX
            }
            y += stepY
        }
        return if (count == 0) 0.0 else total / count
    }

    private companion object {
        const val SAMPLES_PER_AXIS = 32
    }
}
