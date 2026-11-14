package com.ohmytv.core.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QrCodeMatrixTest {

    @Test
    fun `生成包含黑白像素的二维码矩阵`() {
        val matrix = QrCodeMatrix.generate("http://192.168.1.5:8080/?pair=token", 128)

        assertTrue(matrix.width > 0)
        assertEquals(matrix.width * matrix.height, matrix.pixels.size)
        assertTrue(matrix.pixels.any { it == 0xFF000000.toInt() })
        assertTrue(matrix.pixels.any { it == 0xFFFFFFFF.toInt() })
    }

    @Test
    fun `不同内容生成不同矩阵`() {
        val first = QrCodeMatrix.generate("http://192.168.1.5:8080/?pair=a", 64)
        val second = QrCodeMatrix.generate("http://192.168.1.5:8080/?pair=b", 64)

        assertTrue(!first.pixels.contentEquals(second.pixels))
    }
}
