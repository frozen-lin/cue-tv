package com.ohmytv.core.apps.ktcp.tools

/** 云视听极光搜索页的 6 列 × 6 行字母键盘坐标。 */
internal data class KtcpKeyPosition(val row: Int, val col: Int)

/**
 * 键盘按行优先排布，真机走查得到的布局见
 * `.scratch/qigua-ktcp-plugins/walkthrough.md`。
 */
internal object KtcpKeyboard {
    private const val COLS: Int = 6
    private const val LAYOUT = "abcdefghijklmnopqrstuvwxyz1234567890"

    /** 进入搜索页后的默认焦点：第 3 行第 3 列的字母 O。 */
    val ENTRY: KtcpKeyPosition = KtcpKeyPosition(row = 2, col = 2)

    fun positionOf(char: Char): KtcpKeyPosition? {
        val index = LAYOUT.indexOf(char)
        if (index < 0) {
            return null
        }
        return KtcpKeyPosition(row = index / COLS, col = index % COLS)
    }
}
