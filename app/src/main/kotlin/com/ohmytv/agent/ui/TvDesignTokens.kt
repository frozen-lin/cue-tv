package com.ohmytv.agent.ui

import android.graphics.Color

/**
 * 原生 TV 界面设计 token。
 *
 * 语义色与手机网页 `web/src/style.css` 的同名 token 严格对齐（true-black-flat 体系），
 * 保证同一产品两端观感统一；TV 端额外补充焦点态、过扫描安全区与放大字号，服务 10 尺交互。
 */
object TvDesignTokens {

    // ---- 语义色：与 web/src/style.css 同名值一致 ----
    val ground: Int = Color.parseColor("#000000")
    val surface: Int = Color.parseColor("#111111")
    val raised: Int = Color.parseColor("#2A2A2A")
    val active: Int = Color.parseColor("#1A1A1A")
    val line: Int = Color.parseColor("#444444")
    val ink: Int = Color.parseColor("#FFFFFF")
    val muted: Int = Color.parseColor("#B4B4B4")
    val faint: Int = Color.parseColor("#949494")
    val accent: Int = Color.parseColor("#4CB3F0")
    val positive: Int = Color.parseColor("#3FC07A")
    val negative: Int = Color.parseColor("#E5484D")
    val warning: Int = Color.parseColor("#E5A93B")
    val warningTint: Int = Color.parseColor("#2B2414")
    val negativeTint: Int = Color.parseColor("#2C1A20")

    // ---- 确认动作专用色：保留深色底配白字，是 10 尺焦距下焦点可见性的需要 ----
    val deny: Int = Color.parseColor("#8B3A3A")
    val approve: Int = Color.parseColor("#2E7D32")

    // ---- 焦点态：自定义 background 会覆盖系统默认高亮，焦点可发现性全靠这里 ----
    val focusRing: Int = accent
    val focusStrokeWidthDp: Int = 3

    /** 聚焦缩放倍率；进入焦点放大、离开恢复，TV 标准反馈。 */
    const val FOCUS_SCALE: Float = 1.06f

    // ---- 字号（sp）：按约 3 米阅读距离放大，收敛为 6 级 ----
    val displaySp: Float = 40f
    val titleLargeSp: Float = 30f
    val titleSp: Float = 24f
    val bodySp: Float = 18f
    val labelSp: Float = 16f
    val captionSp: Float = 14f

    // ---- 间距（dp）：4 网格 ----
    val spaceXs: Int = 4
    val spaceSm: Int = 8
    val spaceMd: Int = 16
    val spaceLg: Int = 24
    val spaceXl: Int = 32
    val spaceXxl: Int = 48

    // ---- 圆角（dp）----
    val radiusSm: Int = 8
    val radiusMd: Int = 12
    val radiusLg: Int = 20

    // ---- 过扫描安全区（dp）：保住传统电视约 5% 过扫描下的关键内容 ----
    val overscanHorizontal: Int = 48
    val overscanVertical: Int = 32
}
