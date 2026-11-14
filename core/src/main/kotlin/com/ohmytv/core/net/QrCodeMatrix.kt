package com.ohmytv.core.net

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** 二维码像素矩阵；纯 JVM 可测试，不依赖 Android Bitmap。 */
data class QrPixelMatrix(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
)

/** 二维码矩阵生成。二维码内容只包含局域网配对地址。 */
object QrCodeMatrix {
    /** QR 规范建议至少 4 个模块的白色静默区，避免老手机扫码失败。 */
    private const val QUIET_ZONE_MODULES = 4
    private const val BLACK_PIXEL: Int = 0xFF000000.toInt()
    private const val WHITE_PIXEL: Int = 0xFFFFFFFF.toInt()

    fun generate(content: String, sizePx: Int): QrPixelMatrix {
        val hints = mapOf(
            EncodeHintType.MARGIN to QUIET_ZONE_MODULES,
            EncodeHintType.CHARACTER_SET to "UTF-8",
        )
        val matrix = QRCodeWriter().encode(
            content,
            BarcodeFormat.QR_CODE,
            sizePx,
            sizePx,
            hints,
        )
        val width = matrix.width
        val height = matrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                pixels[y * width + x] = if (matrix.get(x, y)) BLACK_PIXEL else WHITE_PIXEL
            }
        }
        return QrPixelMatrix(width = width, height = height, pixels = pixels)
    }
}
