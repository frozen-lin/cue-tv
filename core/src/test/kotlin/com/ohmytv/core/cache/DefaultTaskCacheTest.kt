package com.ohmytv.core.cache

import com.ohmytv.core.agent.TestClock
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DefaultTaskCacheTest {

    private val environment = TaskCacheEnvironment(
        targetPackageName = "com.huawei.himovceie",
        targetAppVersion = "5.0.46",
        uiFingerprint = "fingerprint-a",
        screenWidth = 1920,
        screenHeight = 1080,
    )

    @Test
    fun `单条过期缓存不会清空其他有效条目`() {
        val store = InMemoryTaskCacheStore()
        store.save(entry("播放庆余年", "5.0.46", "fingerprint-a"))
        store.save(entry("打开设置", "5.0.47", "fingerprint-b"))
        val cache = DefaultTaskCache(store, TaskCacheMatcher(), TestClock())

        val match = cache.lookup("打开设置", environment)

        assertNull(match)
        assertEquals(2, store.all().size)
    }

    @Test
    fun `全部条目过期时清空缓存`() {
        val store = InMemoryTaskCacheStore()
        store.save(entry("打开设置", "5.0.47", "fingerprint-b"))
        val cache = DefaultTaskCache(store, TaskCacheMatcher(), TestClock())

        val match = cache.lookup("打开设置", environment)

        assertNull(match)
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `命中快路径时递增成功次数`() {
        val store = InMemoryTaskCacheStore()
        store.save(entry("播放庆余年", "5.0.46", "fingerprint-a"))
        val cache = DefaultTaskCache(store, TaskCacheMatcher(), TestClock())

        val match = cache.lookup("播放庆余年", environment)

        assertEquals(2, match?.entry?.successCount)
        assertEquals(2, store.all().first().successCount)
    }

    @Test
    fun `存储写入失败不会向调用方抛异常`() {
        val cache = DefaultTaskCache(FailingStore(), TaskCacheMatcher(), TestClock())

        cache.record(entry("播放庆余年", "5.0.46", "fingerprint-a"))
        cache.markFailure(entry("播放庆余年", "5.0.46", "fingerprint-a"))
        cache.invalidate("测试")
    }

    @Test
    fun `插件 id 变化时缓存不命中并自动失效`() {
        val store = InMemoryTaskCacheStore()
        store.save(entry("打开设置", "5.0.46", "fingerprint-a").copy(pluginId = "tvbox"))
        val cache = DefaultTaskCache(store, TaskCacheMatcher(), TestClock())

        val match = cache.lookup("打开设置", environment.copy(pluginId = "iqiyi"))

        assertNull(match)
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `旧缓存缺少插件 id 时对新环境失效`() {
        val store = InMemoryTaskCacheStore()
        store.save(entry("打开设置", "5.0.46", "fingerprint-a"))
        val cache = DefaultTaskCache(store, TaskCacheMatcher(), TestClock())

        val match = cache.lookup("打开设置", environment.copy(pluginId = "tvbox"))

        assertNull(match)
        assertTrue(store.all().isEmpty())
    }

    private fun entry(intent: String, version: String, fingerprint: String): TaskCacheEntry {
        val parsed = TaskIntentExtractor.extract(intent)
        return TaskCacheEntry(
            intent = intent,
            normalizedIntent = parsed.skeleton,
            keywords = parsed.commandKeywords.toList(),
            variables = parsed.variables,
            targetPackageName = "com.huawei.himovceie",
            targetAppVersion = version,
            uiFingerprint = fingerprint,
            screenWidth = 1920,
            screenHeight = 1080,
            steps = listOf(
                CachedStep(
                    toolName = "wait",
                    arguments = buildJsonObject { put("ms", 1) },
                ),
            ),
        )
    }

    private class FailingStore : TaskCacheStore {
        override fun load(): List<TaskCacheEntry> = emptyList()

        override fun save(entry: TaskCacheEntry) {
            throw IOException("磁盘不可写")
        }

        override fun invalidate(reason: String) {
            throw IOException("磁盘不可写")
        }

        override fun all(): List<TaskCacheEntry> = emptyList()
    }
}
