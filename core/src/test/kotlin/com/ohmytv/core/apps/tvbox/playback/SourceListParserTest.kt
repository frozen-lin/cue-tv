package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.device.SensitiveTextRedactor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SourceListParserTest {

    @Test
    fun `解析真实影视仓快速搜索来源并拆分来源标题和集数`() {
        val snapshot = SourceListParser.parse(
            realQuickSearchObservation(
                listOf(
                    QuickSourceFixture("玩偶哥哥┃4K弹幕", "庆余年 第一季", "完结"),
                    QuickSourceFixture("热播┃多线", "庆余年 第二季", "全36集"),
                ),
            ),
        )

        assertTrue(snapshot.found)
        assertFalse(snapshot.emptyHint)
        assertEquals(2, snapshot.sources.size)
        assertEquals("玩偶哥哥┃4K弹幕", snapshot.sources[0].name)
        assertEquals("庆余年 第一季", snapshot.sources[0].title)
        assertEquals("完结", snapshot.sources[0].note)
        assertEquals("0.2.0", snapshot.sources[0].nodeId)
        assertEquals("热播┃多线", snapshot.sources[1].name)
        assertEquals("0.2.1", snapshot.sources[1].nodeId)
    }

    @Test
    fun `快速搜索空状态返回 emptyHint 而不是来源列表`() {
        val snapshot = SourceListParser.parse(realQuickSearchEmptyObservation())

        assertTrue(snapshot.found)
        assertTrue(snapshot.emptyHint)
        assertTrue(snapshot.sources.isEmpty())
    }

    @Test
    fun `解析假影视仓来源选择面板`() {
        val snapshot = SourceListParser.parse(mockSourcePanelObservation())

        assertTrue(snapshot.found)
        assertEquals(3, snapshot.sources.size)
        assertEquals("玩偶哥哥 | 4K弹幕", snapshot.sources[0].name)
        assertEquals("热播 | 多线", snapshot.sources[1].name)
        assertEquals("VIP专享 | 会员", snapshot.sources[2].name)
        assertEquals("0.1.0", snapshot.sources[0].nodeId)
    }

    @Test
    fun `快速搜索页即使带搜索摘要也能解析`() {
        val base = realQuickSearchObservation(
            listOf(QuickSourceFixture("玩偶哥哥┃4K弹幕")),
        )
        val observation = base.copy(
            nodes = base.nodes + fixtureNode(
                nodeId = "0.0",
                text = "搜索(1/32)",
                resourceId = "com.huawei.himovceie:id/mSearchTitle",
                bounds = com.ohmytv.core.device.Bounds(0, 0, 400, 40),
            ),
        )

        val snapshot = SourceListParser.parse(observation)

        assertTrue(snapshot.found)
        assertEquals(1, snapshot.sources.size)
        assertEquals("玩偶哥哥┃4K弹幕", snapshot.sources.single().name)
    }

    @Test
    fun `搜索结果页不会被误判为快速搜索页`() {
        val snapshot = SourceListParser.parse(realSearchObservation())

        assertFalse(snapshot.found)
        assertTrue(snapshot.sources.isEmpty())
    }

    @Test
    fun `详情页不会被误判为快速搜索页`() {
        val snapshot = SourceListParser.parse(realDetailObservation(quickSearch = true))

        assertFalse(snapshot.found)
        assertTrue(snapshot.sources.isEmpty())
    }

    @Test
    fun `来源顺序按卡片序号数字排序而不是字符串排序`() {
        val sources = (0 until 12).map { QuickSourceFixture("来源$it") }

        val snapshot = SourceListParser.parse(realQuickSearchObservation(sources))

        assertEquals(
            (0 until 12).map { "来源$it" },
            snapshot.sources.map { it.name },
        )
    }

    @Test
    fun `来源名称中的播放地址和凭证被脱敏`() {
        val snapshot = SourceListParser.parse(
            realQuickSearchObservation(
                listOf(
                    QuickSourceFixture(
                        "热播 token=hidden https://example.test/secret/index.m3u8",
                    ),
                ),
            ),
        )

        assertEquals(1, snapshot.sources.size)
        val name = snapshot.sources.single().name
        assertFalse(name.contains("token=hidden"))
        assertFalse(name.contains("m3u8"))
        assertFalse(name.contains("example.test"))
        assertTrue(name.contains(SensitiveTextRedactor.MASK))
    }
}
