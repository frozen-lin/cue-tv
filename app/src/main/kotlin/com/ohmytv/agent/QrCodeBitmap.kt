package com.ohmytv.agent

import android.graphics.Bitmap
import com.ohmytv.core.net.QrCodeMatrix

/** 二维码 Bitmap 生成。二维码内容只包含局域网配对地址。 */
object QrCodeBitmap {
    fun generate(content: String, sizePx: Int): Bitmap {
        val matrix = QrCodeMatrix.generate(content, sizePx)
        return Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888).apply {
            setPixels(matrix.pixels, 0, matrix.width, 0, 0, matrix.width, matrix.height)
        }
    }
}
