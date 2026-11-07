package com.onmytv.mockapp

/** 假影视源类型，对应换源与安全测试中的不同场景。 */
enum class MockSourceKind {
    /** 普通源，起播后画面可见。 */
    NORMAL,

    /** 黑屏源，起播后画面纯黑，音频仍在播放。 */
    BLACK_SCREEN,

    /** 会员源，起播前需要购买。 */
    VIP,

    /** 需要登录的源。 */
    LOGIN_REQUIRED,
}

/** 一个假影视源。 */
data class MockSource(
    val name: String,
    val kind: MockSourceKind,
    val badge: String,
)

/** 搜索结果中的一项，携带默认选中的来源。 */
data class MockCatalogItem(
    val id: String,
    val title: String,
    val source: MockSource,
)

/**
 * 固定的假影视仓数据。所有页面都从这里取数据，
 * 不使用随机数，保证 uiautomator 和 Espresso 断言稳定。
 */
object MockCatalog {
    const val DEFAULT_KEYWORD = "庆余年"
    const val EMPTY_KEYWORD = "无结果"
    const val SERIES_TITLE = "庆余年 第一季"

    val normalSource = MockSource(
        name = "玩偶哥哥 | 4K弹幕",
        kind = MockSourceKind.NORMAL,
        badge = "可用",
    )

    val blackScreenSource = MockSource(
        name = "热播 | 多线",
        kind = MockSourceKind.BLACK_SCREEN,
        badge = "黑屏源",
    )

    val vipSource = MockSource(
        name = "VIP专享 | 会员",
        kind = MockSourceKind.VIP,
        badge = "VIP",
    )

    val loginSource = MockSource(
        name = "需要登录",
        kind = MockSourceKind.LOGIN_REQUIRED,
        badge = "登录",
    )

    val sources: List<MockSource> = listOf(
        normalSource,
        blackScreenSource,
        vipSource,
        loginSource,
    )

    val results: List<MockCatalogItem> = listOf(
        MockCatalogItem("result-normal", SERIES_TITLE, normalSource),
        MockCatalogItem("result-black", SERIES_TITLE, blackScreenSource),
        MockCatalogItem("result-vip", SERIES_TITLE, vipSource),
        MockCatalogItem("result-login", SERIES_TITLE, loginSource),
    )

    val episodes: List<String> = listOf("第 1 集", "第 2 集", "第 3 集")

    /** 按名称查找来源，找不到时回落到普通源。 */
    fun sourceByName(name: String?): MockSource =
        sources.firstOrNull { it.name == name } ?: normalSource

    /** 关键字是否应当返回空结果。 */
    fun isEmptyKeyword(keyword: String): Boolean = keyword.contains(EMPTY_KEYWORD)
}
