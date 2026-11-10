package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.Observation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackUiParserTest {

    @Test
    fun `真实影视仓详情页识别标题来源剧集与预览窗`() {
        val snapshot = PlaybackUiParser.parse(realDetailObservation(episodeCount = 3))

        assertTrue(snapshot.detailVisible)
        assertFalse(snapshot.playerVisible)
        assertFalse(snapshot.fullscreen)
        assertEquals("庆余年", snapshot.title)
        assertEquals("来源：玩偶哥哥┃4K弹幕", snapshot.source)
        assertEquals(listOf(1, 2, 3), snapshot.episodes.map { it.index })
        assertEquals(listOf("1", "2", "3"), snapshot.episodes.map { it.label })
        assertEquals("0.1.0", snapshot.previewNodeId)
        assertTrue(snapshot.episodes.first().focused)
    }

    @Test
    fun `剧集按屏幕位置排序而不是按节点出现顺序`() {
        val observation = Observation(
            packageName = "com.huawei.himovceie",
            nodes = listOf(
                fixtureNode(
                    nodeId = "0.0",
                    text = "庆余年",
                    resourceId = "com.huawei.himovceie:id/tvName",
                    bounds = Bounds(825, 15, 1845, 61),
                ),
                fixtureNode(
                    nodeId = "0.1",
                    text = "来源：玩偶哥哥",
                    resourceId = "com.huawei.himovceie:id/tvSite",
                    bounds = Bounds(825, 69, 1200, 103),
                ),
                fixtureNode(
                    nodeId = "0.9.1",
                    text = "3",
                    resourceId = "com.huawei.himovceie:id/tvSeries",
                    bounds = Bounds(669, 674, 953, 749),
                ),
                fixtureNode(
                    nodeId = "0.9.0",
                    text = "1",
                    resourceId = "com.huawei.himovceie:id/tvSeries",
                    bounds = Bounds(75, 674, 358, 749),
                ),
                fixtureNode(
                    nodeId = "0.9.2",
                    text = "2",
                    resourceId = "com.huawei.himovceie:id/tvSeries",
                    bounds = Bounds(372, 674, 655, 749),
                ),
            ),
        )

        val snapshot = PlaybackUiParser.parse(observation)

        assertEquals(listOf("1", "2", "3"), snapshot.episodes.map { it.label })
    }

    @Test
    fun `播放页识别为全屏播放器`() {
        val snapshot = PlaybackUiParser.parse(
            realDetailObservation(episodeCount = 3, playerVisible = true, fullscreen = true),
        )

        assertTrue(snapshot.playerVisible)
        assertTrue(snapshot.fullscreen)
        assertEquals("0.1.0", snapshot.previewNodeId)
    }

    @Test
    fun `点击预览窗进入全屏后仍能识别播放器`() {
        val snapshot = PlaybackUiParser.parse(realDetailObservation(playerVisible = false))

        assertFalse(snapshot.fullscreen)
        assertEquals("0.1.0", snapshot.previewNodeId)
    }

    @Test
    fun `假影视仓详情页识别剧集和播放按钮`() {
        val snapshot = PlaybackUiParser.parse(mockDetailObservation(episodeCount = 3))

        assertTrue(snapshot.detailVisible)
        assertEquals("庆余年 第一季", snapshot.title)
        assertEquals("玩偶哥哥 | 4K弹幕", snapshot.source)
        assertEquals(listOf(1, 2, 3), snapshot.episodes.map { it.index })
        assertEquals(listOf("第 1 集", "第 2 集", "第 3 集"), snapshot.episodes.map { it.label })
        assertEquals("0.3", snapshot.playButtonNodeId)
    }

    @Test
    fun `假影视仓播放页是全屏且包含播放状态文本`() {
        val snapshot = PlaybackUiParser.parse(mockPlayerObservation(playing = true))

        assertTrue(snapshot.playerVisible)
        assertTrue(snapshot.fullscreen)
        assertEquals("播放中", snapshot.playerStateText)
        assertEquals("0.1", snapshot.stateNodeId)
    }

    @Test
    fun `标题来源中的地址与凭证被脱敏且播放地址原文不进入快照`() {
        val observation = Observation(
            packageName = "com.huawei.himovceie",
            nodes = listOf(
                fixtureNode(
                    nodeId = "0.0",
                    text = "庆余年 https://example.test/a.m3u8?token=secret",
                    resourceId = "com.huawei.himovceie:id/tvName",
                    bounds = Bounds(825, 15, 1845, 61),
                ),
                fixtureNode(
                    nodeId = "0.1",
                    text = "来源：播放地址：https://example.test/a.m3u8?token=secret",
                    resourceId = "com.huawei.himovceie:id/tvSite",
                    bounds = Bounds(825, 69, 1200, 103),
                ),
                fixtureNode(
                    nodeId = "0.2",
                    text = "https://example.test/secret/index.m3u8?token=hidden",
                    resourceId = "com.huawei.himovceie:id/tvPlayUrl",
                    bounds = Bounds(0, 0, 1, 1),
                ),
            ),
        )

        val snapshot = PlaybackUiParser.parse(observation)

        assertFalse(snapshot.title.orEmpty().contains("http"))
        assertFalse(snapshot.title.orEmpty().contains("m3u8"))
        assertFalse(snapshot.title.orEmpty().contains("token"))
        assertFalse(snapshot.source.orEmpty().contains("http"))
        assertFalse(snapshot.source.orEmpty().contains("secret"))
        assertNull(snapshot.episodes.firstOrNull()?.label?.takeIf { it.contains("http") })
    }

    @Test
    fun `假影视仓播放器暂停状态可识别`() {
        val snapshot = PlaybackUiParser.parse(mockPlayerObservation(playing = false))

        assertTrue(snapshot.playerVisible)
        assertTrue(snapshot.fullscreen)
        assertEquals("已暂停", snapshot.playerStateText)
    }

    @Test
    fun `空观测不会误判为详情页或播放页`() {
        val snapshot = PlaybackUiParser.parse(Observation())

        assertFalse(snapshot.detailVisible)
        assertFalse(snapshot.playerVisible)
        assertFalse(snapshot.fullscreen)
        assertTrue(snapshot.episodes.isEmpty())
        assertNull(snapshot.previewNodeId)
    }

    @Test
    fun `普通搜索结果页不会被误判为详情页`() {
        val snapshot = PlaybackUiParser.parse(realSearchObservation())

        assertFalse(snapshot.detailVisible)
        assertFalse(snapshot.playerVisible)
        assertTrue(snapshot.episodes.isEmpty())
    }
}
