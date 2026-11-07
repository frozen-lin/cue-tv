package com.ohmytv.core.cache

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TaskCacheStoreTest {

    private val tempDirs = mutableListOf<File>()

    @AfterTest
    fun cleanup() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    @Test
    fun `内存存储可以保存读取和失效`() {
        val store = InMemoryTaskCacheStore()
        store.save(entry(steps = 1))

        assertEquals(1, store.all().size)
        assertEquals(1, store.load().size)

        store.invalidate("版本变化")

        assertTrue(store.all().isEmpty())
        assertEquals("版本变化", store.lastInvalidateReason)
    }

    @Test
    fun `内存存储按包名和骨架替换同一条目`() {
        val store = InMemoryTaskCacheStore()
        store.save(entry(steps = 1))
        store.save(entry(steps = 2))

        assertEquals(1, store.all().size)
        assertEquals(2, store.all().first().steps.size)
    }

    @Test
    fun `文件存储可以完成 JSON 往返`() {
        val file = File(tempDir(), "task-cache.json")
        val store = FileTaskCacheStore(file)

        store.save(entry(steps = 2))

        assertTrue(file.exists())
        val loaded = store.all()
        assertEquals(1, loaded.size)
        assertEquals("打开影视仓搜索庆余年并播放", loaded.first().intent)
        assertEquals(2, loaded.first().steps.size)
        assertEquals("id/search", loaded.first().steps.last().selector?.resourceId)
        assertEquals("5.0.46", loaded.first().targetAppVersion)
        assertEquals(1, loaded.first().successCount)
    }

    @Test
    fun `文件存储失效后删除文件`() {
        val file = File(tempDir(), "task-cache.json")
        val store = FileTaskCacheStore(file)
        store.save(entry(steps = 1))

        store.invalidate("界面指纹变化")

        assertFalse(file.exists())
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `损坏的缓存文件读取为空列表`() {
        val file = File(tempDir(), "task-cache.json")
        file.writeText("这不是 JSON")

        assertTrue(FileTaskCacheStore(file).all().isEmpty())
    }

    @Test
    fun `文件存储写入后不残留临时文件`() {
        val directory = tempDir()
        val file = File(directory, "task-cache.json")
        FileTaskCacheStore(file).save(entry(steps = 1))

        assertFalse(File(directory, "task-cache.json.tmp").exists())
    }

    @Test
    fun `缓存文件不包含播放地址或令牌`() {
        val file = File(tempDir(), "task-cache.json")
        val store = FileTaskCacheStore(file)
        store.save(
            entry(
                steps = 1,
                summary = "已开始播放《庆余年》",
            ),
        )

        val sensitiveExtension = listOf("m", "3", "u", "8").joinToString("")
        val playUrlField = listOf("tv", "Play", "Url").joinToString("")
        val text = file.readText()
        assertFalse(text.contains(sensitiveExtension, ignoreCase = true))
        assertFalse(text.contains(playUrlField, ignoreCase = true))
        assertFalse(text.contains("http" + "://", ignoreCase = true))
        assertFalse(text.contains("access" + "_token", ignoreCase = true))
    }

    private fun tempDir(): File {
        val dir = Files.createTempDirectory("task-cache-test").toFile()
        tempDirs += dir
        return dir
    }

    private fun entry(steps: Int, summary: String = "任务完成"): TaskCacheEntry {
        val cachedSteps = (0 until steps).map { index ->
            CachedStep(
                toolName = if (index == 0) "launch_app" else "search",
                arguments = buildJsonObject {
                    if (index == 0) {
                        put("packageName", JsonPrimitive("com.huawei.himovceie"))
                    } else {
                        put("keyword", JsonPrimitive("{{title}}"))
                    }
                },
                selector = if (index == 0) null else CachedSelector(resourceId = "id/search"),
                anchor = ExpectedAnchor(text = "首页", focused = true, mediaState = "idle"),
            )
        }
        return TaskCacheEntry(
            intent = "打开影视仓搜索庆余年并播放",
            normalizedIntent = "打开影视仓搜索并播放",
            keywords = listOf("打开", "搜索", "播放"),
            variables = mapOf("title" to "庆余年"),
            targetPackageName = "com.huawei.himovceie",
            targetAppVersion = "5.0.46",
            uiFingerprint = "fingerprint-a",
            screenWidth = 1920,
            screenHeight = 1080,
            steps = cachedSteps,
            finalAnchor = ExpectedAnchor(text = "详情页"),
            result = TaskCacheResult(
                summary = summary,
                title = "{{title}}",
                episode = 1,
                playbackState = "playing",
            ),
        )
    }
}
