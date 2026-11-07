package com.ohmytv.core.cache

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TaskIntentMatcherTest {

    private val matcher = TaskCacheMatcher()
    private val environment = TaskCacheEnvironment(
        targetPackageName = "com.huawei.himovceie",
        targetAppVersion = "5.0.46",
        uiFingerprint = "fingerprint-a",
        screenWidth = 1920,
        screenHeight = 1080,
    )

    @Test
    fun `相同意图匹配且相似度为 1`() {
        val match = matcher.match(
            intent = "打开影视仓搜索庆余年并播放",
            entries = listOf(entry("打开影视仓搜索庆余年并播放")),
            environment = environment,
        )

        assertNotNull(match)
        assertEquals(1.0, match.score, 0.0001)
        assertEquals("庆余年", match.variables["title"])
    }

    @Test
    fun `片名不同但命令骨架相同仍匹配并替换片名变量`() {
        val match = matcher.match(
            intent = "打开影视仓搜索繁花并播放",
            entries = listOf(entry("打开影视仓搜索庆余年并播放")),
            environment = environment,
        )

        assertNotNull(match)
        assertEquals("繁花", match.variables["title"])
    }

    @Test
    fun `剧集不同仍匹配并替换剧集变量`() {
        val match = matcher.match(
            intent = "播放庆余年第三集",
            entries = listOf(entry("播放庆余年第一集")),
            environment = environment,
        )

        assertNotNull(match)
        assertEquals("庆余年", match.variables["title"])
        assertEquals("3", match.variables["episode"])
    }

    @Test
    fun `不相关意图不匹配`() {
        val match = matcher.match(
            intent = "打开设置",
            entries = listOf(entry("打开影视仓搜索庆余年并播放")),
            environment = environment,
        )

        assertNull(match)
    }

    @Test
    fun `命令类型不同不匹配`() {
        val match = matcher.match(
            intent = "暂停播放",
            entries = listOf(entry("打开影视仓搜索庆余年并播放")),
            environment = environment,
        )

        assertNull(match)
    }

    @Test
    fun `目标应用版本不同不匹配`() {
        val match = matcher.match(
            intent = "打开影视仓搜索庆余年并播放",
            entries = listOf(entry("打开影视仓搜索庆余年并播放")),
            environment = environment.copy(targetAppVersion = "5.0.47"),
        )

        assertNull(match)
    }

    @Test
    fun `界面指纹不同不匹配`() {
        val match = matcher.match(
            intent = "打开影视仓搜索庆余年并播放",
            entries = listOf(entry("打开影视仓搜索庆余年并播放")),
            environment = environment.copy(uiFingerprint = "fingerprint-b"),
        )

        assertNull(match)
    }

    @Test
    fun `屏幕尺寸不同不匹配`() {
        val match = matcher.match(
            intent = "打开影视仓搜索庆余年并播放",
            entries = listOf(entry("打开影视仓搜索庆余年并播放")),
            environment = environment.copy(screenWidth = 1280),
        )

        assertNull(match)
    }

    @Test
    fun `当前意图缺少缓存中的片名变量时不匹配`() {
        val match = matcher.match(
            intent = "打开影视仓搜索并播放",
            entries = listOf(entry("打开影视仓搜索庆余年并播放")),
            environment = environment,
        )

        assertNull(match)
    }

    @Test
    fun `归一化会去掉空白和标点`() {
        val normalized = TaskIntentExtractor.normalize("  打开影视仓，搜索《庆余年》并播放！ ")

        assertEquals("打开影视仓搜索庆余年并播放", normalized)
    }

    @Test
    fun `相同骨架的相似度高于不相关意图`() {
        val base = TaskIntentExtractor.extract("打开影视仓搜索庆余年并播放")
        val similar = TaskIntentExtractor.extract("打开影视仓搜索繁花并播放")
        val unrelated = TaskIntentExtractor.extract("打开设置")

        assertTrue(matcher.similarity(base, similar) >= 0.6)
        assertTrue(matcher.similarity(base, unrelated) < 0.6)
    }

    @Test
    fun `无第字的剧集也能提取变量`() {
        val parsed = TaskIntentExtractor.extract("播放庆余年3集")

        assertEquals("3", parsed.variables["episode"])
        assertEquals("庆余年", parsed.variables["title"])
    }

    private fun entry(intent: String): TaskCacheEntry {
        val parsed = TaskIntentExtractor.extract(intent)
        return TaskCacheEntry(
            intent = intent,
            normalizedIntent = parsed.skeleton,
            keywords = parsed.commandKeywords.toList(),
            variables = parsed.variables,
            targetPackageName = requireNotNull(environment.targetPackageName),
            targetAppVersion = environment.targetAppVersion,
            uiFingerprint = environment.uiFingerprint,
            screenWidth = environment.screenWidth,
            screenHeight = environment.screenHeight,
        )
    }
}
