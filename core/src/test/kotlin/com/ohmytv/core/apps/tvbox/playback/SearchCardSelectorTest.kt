package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.search.SearchCard
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SearchCardSelectorTest {

    @Test
    fun `关键词与标题完全一致时优先于第一条`() {
        val cards = listOf(
            SearchCard(title = "庆余年 第二季", nodeId = "0.1"),
            SearchCard(title = "庆余年", nodeId = "0.2"),
        )

        assertEquals("0.2", SearchCardSelector.select(cards, "庆余年")?.nodeId)
    }

    @Test
    fun `标题比较忽略书名号空格和大小写`() {
        val cards = listOf(
            SearchCard(title = "庆余年 第二季", nodeId = "0.1"),
            SearchCard(title = "《庆余年》", nodeId = "0.2"),
        )

        assertEquals("0.2", SearchCardSelector.select(cards, " 庆余年 ")?.nodeId)
    }

    @Test
    fun `没有精确匹配时回退到第一条`() {
        val cards = listOf(
            SearchCard(title = "庆余年 第二季", nodeId = "0.1"),
            SearchCard(title = "庆余年 第一季", nodeId = "0.2"),
        )

        assertEquals("0.1", SearchCardSelector.select(cards, "庆余年")?.nodeId)
    }

    @Test
    fun `空卡片列表返回空`() {
        assertNull(SearchCardSelector.select(emptyList(), "庆余年"))
    }

    @Test
    fun `没有关键词时选择第一条`() {
        val cards = listOf(
            SearchCard(title = "庆余年 第二季", nodeId = "0.1"),
            SearchCard(title = "庆余年", nodeId = "0.2"),
        )

        assertEquals("0.1", SearchCardSelector.select(cards, null)?.nodeId)
    }

    @Test
    fun `多个精确匹配时保持原有顺序`() {
        val cards = listOf(
            SearchCard(title = "庆余年", nodeId = "0.1"),
            SearchCard(title = "庆余年", nodeId = "0.2"),
        )

        assertEquals("0.1", SearchCardSelector.select(cards, "庆余年")?.nodeId)
    }
}
