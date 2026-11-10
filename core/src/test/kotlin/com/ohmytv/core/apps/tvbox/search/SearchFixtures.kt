package com.ohmytv.core.apps.tvbox.search

import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.UiNode

internal const val REAL_PACKAGE: String = "com.huawei.himovceie"
internal const val REAL_PREFIX: String = "$REAL_PACKAGE:id/"
internal const val MOCK_PACKAGE: String = "com.ohmytv.mockapp"
internal const val MOCK_PREFIX: String = "$MOCK_PACKAGE:id/"

internal fun uiNode(
    nodeId: String,
    text: String? = null,
    contentDescription: String? = null,
    resourceId: String? = null,
    clickable: Boolean = false,
    focused: Boolean = false,
): UiNode = UiNode(
    nodeId = nodeId,
    text = text,
    contentDescription = contentDescription,
    resourceId = resourceId,
    bounds = Bounds(left = 0, top = 0, right = 100, bottom = 100),
    clickable = clickable,
    focused = focused,
)

internal data class TvboxCard(
    val title: String,
    val source: String,
    val note: String,
)

/** 构造真实影视仓结果页结构，不包含任何播放地址或凭证。 */
internal fun realTvboxObservation(
    summary: String = "搜索(12/32)",
    cards: List<TvboxCard> = listOf(
        TvboxCard("庆余年", "玩偶哥哥┃4K弹幕", "全36集"),
        TvboxCard("庆余年 第二季", "热播┃多线", "已完结"),
    ),
    extraNodes: List<UiNode> = emptyList(),
): Observation {
    val nodes = mutableListOf<UiNode>()
    // 左侧搜索词侧栏，解析时必须忽略。
    nodes += uiNode("0.0", text = "庆余年", resourceId = REAL_PREFIX + "mGridViewWord")
    nodes += uiNode("0.1", text = summary, resourceId = REAL_PREFIX + "mSearchTitle")
    nodes += uiNode("0.2", resourceId = REAL_PREFIX + "mGridView")
    cards.forEachIndexed { index, card ->
        val cardPath = "0.2.$index"
        nodes += uiNode(cardPath, resourceId = REAL_PREFIX + "card", clickable = true)
        nodes += uiNode("$cardPath.0", resourceId = REAL_PREFIX + "ivCover")
        nodes += uiNode("$cardPath.2.1", text = card.title, resourceId = REAL_PREFIX + "tvName")
        nodes += uiNode("$cardPath.2.2", text = card.source, resourceId = REAL_PREFIX + "tvYear")
        nodes += uiNode("$cardPath.2.3", text = card.note, resourceId = REAL_PREFIX + "tvNote")
    }
    nodes += extraNodes
    return Observation(packageName = REAL_PACKAGE, nodes = nodes)
}

internal data class MockCard(
    val title: String,
    val badge: String,
)

/** 构造假影视仓结果页结构。 */
internal fun mockObservation(
    cards: List<MockCard> = listOf(
        MockCard("庆余年", "玩偶哥哥 · 4K弹幕"),
        MockCard("庆余年 第二季", "热播 · 多线"),
        MockCard("庆余年 特别篇", "会员专享 · VIP"),
        MockCard("庆余年 花絮", "需要登录"),
    ),
    totalSources: Int = 4,
): Observation {
    val nodes = mutableListOf<UiNode>()
    nodes += uiNode("0.0", text = "搜索词：庆余年", resourceId = MOCK_PREFIX + "mock_search_keyword")
    nodes += uiNode(
        "0.1",
        text = "搜索(${cards.size}/$totalSources)",
        resourceId = MOCK_PREFIX + "mock_search_summary",
    )
    if (cards.isEmpty()) {
        nodes += uiNode(
            "0.2",
            text = "没有找到相关结果",
            resourceId = MOCK_PREFIX + "mock_empty_result",
        )
    }
    cards.forEachIndexed { index, card ->
        val cardPath = "0.3.$index"
        nodes += uiNode(
            cardPath,
            contentDescription = "${card.title}，来源 ${card.badge}",
            resourceId = MOCK_PREFIX + "mock_result_item_$index",
            clickable = true,
        )
        nodes += uiNode("$cardPath.0", text = card.title, resourceId = MOCK_PREFIX + "mock_result_title")
        nodes += uiNode("$cardPath.1", text = card.badge, resourceId = MOCK_PREFIX + "mock_result_badge")
    }
    return Observation(packageName = MOCK_PACKAGE, nodes = nodes)
}

/** 假影视仓首页搜索入口。 */
internal fun mockHomeObservation(
    inputNodeId: String = "0.0",
    buttonNodeId: String = "0.1",
): Observation = Observation(
    packageName = MOCK_PACKAGE,
    nodes = listOf(
        uiNode(inputNodeId, resourceId = MOCK_PREFIX + "mock_search_input", focused = true),
        uiNode(buttonNodeId, text = "搜索", resourceId = MOCK_PREFIX + "mock_search_button", clickable = true),
    ),
)

/** 真实影视仓搜索页。 */
internal fun realSearchObservation(
    inputNodeId: String = "0.1",
    buttonNodeId: String = "0.2",
): Observation = Observation(
    packageName = REAL_PACKAGE,
    nodes = listOf(
        uiNode("0.0", text = "庆余年", resourceId = REAL_PREFIX + "mGridViewWord"),
        uiNode(inputNodeId, resourceId = REAL_PREFIX + "etSearch"),
        uiNode(buttonNodeId, text = "搜索", resourceId = REAL_PREFIX + "tvSearch", clickable = true),
    ),
)
