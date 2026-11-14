package com.ohmytv.core.apps.tvbox.search

import com.ohmytv.core.apps.tvbox.TvBoxPlugin
import com.ohmytv.core.device.SensitiveFieldRegistry
import com.ohmytv.core.device.SensitiveTextRedactor
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SearchResultParserTest {

    @BeforeTest
    fun installPluginSensitiveFields() {
        SensitiveTextRedactor.installFieldRegistry(
            SensitiveFieldRegistry.of(TvBoxPlugin().sensitiveFields),
        )
    }

    @AfterTest
    fun resetSensitiveFields() {
        SensitiveTextRedactor.installFieldRegistry(SensitiveFieldRegistry.EMPTY)
    }

    @Test
    fun `解析真实影视仓汇总和卡片并忽略搜索词侧栏`() {
        val snapshot = SearchResultParser.parse(realTvboxObservation())

        assertTrue(snapshot.found)
        assertEquals(12, snapshot.resultCount)
        assertEquals(32, snapshot.totalSources)
        assertEquals(2, snapshot.cards.size)
        assertEquals("庆余年", snapshot.cards[0].title)
        assertEquals("玩偶哥哥┃4K弹幕", snapshot.cards[0].source)
        assertEquals("全36集", snapshot.cards[0].note)
        assertEquals("0.2.0", snapshot.cards[0].nodeId)
        assertEquals("庆余年 第二季", snapshot.cards[1].title)
        assertFalse(snapshot.cards.any { it.title == "庆余年" && it.source == null && it.nodeId == "0.0" })
    }

    @Test
    fun `真实影视仓零结果时保留数量`() {
        val snapshot = SearchResultParser.parse(
            realTvboxObservation(summary = "搜索(0/32)", cards = emptyList()),
        )

        assertTrue(snapshot.found)
        assertEquals(0, snapshot.resultCount)
        assertEquals(32, snapshot.totalSources)
        assertTrue(snapshot.cards.isEmpty())
    }

    @Test
    fun `解析假影视仓结果卡片`() {
        val snapshot = SearchResultParser.parse(mockObservation())

        assertTrue(snapshot.found)
        assertEquals(4, snapshot.resultCount)
        assertEquals(4, snapshot.totalSources)
        assertEquals(4, snapshot.cards.size)
        assertEquals("庆余年", snapshot.cards[0].title)
        assertEquals("玩偶哥哥 · 4K弹幕", snapshot.cards[0].source)
        assertEquals("0.3.0", snapshot.cards[0].nodeId)
    }

    @Test
    fun `解析假影视仓空结果提示`() {
        val snapshot = SearchResultParser.parse(mockObservation(cards = emptyList(), totalSources = 0))

        assertTrue(snapshot.found)
        assertEquals(0, snapshot.resultCount)
        assertTrue(snapshot.emptyHint)
        assertTrue(snapshot.cards.isEmpty())
    }

    @Test
    fun `没有搜索结果页时标记为未找到`() {
        val snapshot = SearchResultParser.parse(mockHomeObservation())

        assertFalse(snapshot.found)
        assertEquals(null, snapshot.resultCount)
        assertTrue(snapshot.cards.isEmpty())
    }

    @Test
    fun `卡片文本中的地址与凭证被脱敏`() {
        val snapshot = SearchResultParser.parse(
            realTvboxObservation(
                cards = listOf(
                    TvboxCard(
                        title = "庆余年 https://example.test/a.m3u8?token=secret",
                        source = "播放地址：https://example.test/live?token=abc",
                        note = "tvPlayUrl=secret-value",
                    ),
                ),
            ),
        )

        val card = snapshot.cards.single()
        assertFalse(card.title.contains("http"))
        assertFalse(card.title.contains("m3u8"))
        assertFalse(card.title.contains("token=secret"))
        assertFalse(card.source.orEmpty().contains("http"))
        assertFalse(card.note.orEmpty().contains("secret-value"))
        assertTrue(card.title.contains("[已隐藏]"))
    }

    @Test
    fun `tvPlayUrl 节点不会进入卡片字段`() {
        val snapshot = SearchResultParser.parse(
            realTvboxObservation(
                extraNodes = listOf(
                    uiNode(
                        nodeId = "0.2.0.9",
                        text = "https://example.test/play?token=secret",
                        resourceId = REAL_PREFIX + "tvPlayUrl",
                    ),
                ),
            ),
        )

        val allText = snapshot.cards.flatMap { listOf(it.title, it.source.orEmpty(), it.note.orEmpty()) }
        assertFalse(allText.any { it.contains("example.test") || it.contains("secret") })
    }

    @Test
    fun `空观测返回未找到`() {
        val snapshot = SearchResultParser.parse(com.ohmytv.core.device.Observation())

        assertFalse(snapshot.found)
        assertTrue(snapshot.cards.isEmpty())
    }

    @Test
    fun `嵌套节点也能解析真实影视仓卡片`() {
        val observation = com.ohmytv.core.device.Observation(
            packageName = REAL_PACKAGE,
            nodes = listOf(
                uiNode("0", contentDescription = "根节点").let { root ->
                    root.copy(
                        children = listOf(
                            uiNode("0.0", text = "搜索(1/1)", resourceId = REAL_PREFIX + "mSearchTitle"),
                            uiNode("0.1", resourceId = REAL_PREFIX + "mGridView").copy(
                                children = listOf(
                                    uiNode("0.1.0", resourceId = REAL_PREFIX + "card").copy(
                                        children = listOf(
                                            uiNode(
                                                "0.1.0.1",
                                                text = "庆余年",
                                                resourceId = REAL_PREFIX + "tvName",
                                            ),
                                        ),
                                    ),
                                ),
                            ),
                        ),
                    )
                },
            ),
        )

        val snapshot = SearchResultParser.parse(observation)

        assertEquals(1, snapshot.cards.size)
        assertEquals("庆余年", snapshot.cards.single().title)
    }

    @Test
    fun `缺少网格时按 tvName 父路径解析卡片`() {
        val snapshot = SearchResultParser.parse(
            com.ohmytv.core.device.Observation(
                packageName = REAL_PACKAGE,
                nodes = listOf(
                    uiNode("0.0", text = "搜索(1/1)", resourceId = REAL_PREFIX + "mSearchTitle"),
                    uiNode("0.2.0.1", text = "庆余年", resourceId = REAL_PREFIX + "tvName"),
                    uiNode("0.2.0.2", text = "玩偶哥哥", resourceId = REAL_PREFIX + "tvYear"),
                ),
            ),
        )

        assertEquals(1, snapshot.cards.size)
        assertEquals("0.2.0", snapshot.cards.single().nodeId)
        assertEquals("玩偶哥哥", snapshot.cards.single().source)
    }

    @Test
    fun `假影视仓卡片容器缺失时按标题父路径解析`() {
        val snapshot = SearchResultParser.parse(
            com.ohmytv.core.device.Observation(
                packageName = MOCK_PACKAGE,
                nodes = listOf(
                    uiNode("0.0", text = "搜索(1/1)", resourceId = MOCK_PREFIX + "mock_search_summary"),
                    uiNode("0.3.0.0", text = "庆余年", resourceId = MOCK_PREFIX + "mock_result_title"),
                    uiNode("0.3.0.1", text = "玩偶哥哥", resourceId = MOCK_PREFIX + "mock_result_badge"),
                ),
            ),
        )

        assertEquals(1, snapshot.cards.size)
        assertEquals("0.3.0", snapshot.cards.single().nodeId)
    }

    @Test
    fun `只有空结果提示时也视为已找到结果页`() {
        val snapshot = SearchResultParser.parse(
            com.ohmytv.core.device.Observation(
                packageName = MOCK_PACKAGE,
                nodes = listOf(
                    uiNode(
                        "0.0",
                        text = "没有找到相关结果",
                        resourceId = MOCK_PREFIX + "mock_empty_result",
                    ),
                ),
            ),
        )

        assertTrue(snapshot.found)
        assertTrue(snapshot.emptyHint)
    }

    @Test
    fun `内容描述可作为卡片标题`() {
        val snapshot = SearchResultParser.parse(
            com.ohmytv.core.device.Observation(
                packageName = REAL_PACKAGE,
                nodes = listOf(
                    uiNode("0.0", text = "搜索(1/1)", resourceId = REAL_PREFIX + "mSearchTitle"),
                    uiNode("0.1", resourceId = REAL_PREFIX + "mGridView"),
                    uiNode("0.1.0", resourceId = REAL_PREFIX + "card"),
                    uiNode(
                        "0.1.0.1",
                        contentDescription = "庆余年",
                        resourceId = REAL_PREFIX + "tvName",
                    ),
                ),
            ),
        )

        assertEquals("庆余年", snapshot.cards.single().title)
    }

    @Test
    fun `没有标题的卡片容器被忽略`() {
        val snapshot = SearchResultParser.parse(
            com.ohmytv.core.device.Observation(
                packageName = REAL_PACKAGE,
                nodes = listOf(
                    uiNode("0.0", text = "搜索(1/1)", resourceId = REAL_PREFIX + "mSearchTitle"),
                    uiNode("0.1", resourceId = REAL_PREFIX + "mGridView"),
                    uiNode("0.1.0", resourceId = REAL_PREFIX + "card"),
                ),
            ),
        )

        assertTrue(snapshot.cards.isEmpty())
    }

    @Test
    fun `根节点标题路径不产生卡片`() {
        val snapshot = SearchResultParser.parse(
            com.ohmytv.core.device.Observation(
                packageName = REAL_PACKAGE,
                nodes = listOf(
                    uiNode("0", text = "庆余年", resourceId = REAL_PREFIX + "tvName"),
                ),
            ),
        )

        assertTrue(snapshot.cards.isEmpty())
    }
}
