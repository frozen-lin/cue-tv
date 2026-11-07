package com.ohmytv.core.cache

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 成功路径缓存的持久化接口。 */
interface TaskCacheStore {
    /** 从持久化介质读取全部条目；读取失败时返回空列表。 */
    fun load(): List<TaskCacheEntry>

    /** 保存或替换同骨架的条目。 */
    fun save(entry: TaskCacheEntry)

    /** 清空全部缓存并记录失效原因。 */
    fun invalidate(reason: String)

    /** 当前可见的全部条目。 */
    fun all(): List<TaskCacheEntry>
}

/** 测试用内存实现。 */
class InMemoryTaskCacheStore : TaskCacheStore {
    private val lock = Any()
    private var entries: List<TaskCacheEntry> = emptyList()

    @Volatile
    var lastInvalidateReason: String? = null
        private set

    override fun load(): List<TaskCacheEntry> = all()

    override fun save(entry: TaskCacheEntry) {
        synchronized(lock) {
            val key = entry.cacheKey()
            entries = entries.filterNot { it.cacheKey() == key } + entry
        }
    }

    override fun invalidate(reason: String) {
        synchronized(lock) {
            lastInvalidateReason = reason
            entries = emptyList()
        }
    }

    override fun all(): List<TaskCacheEntry> = synchronized(lock) { entries }
}

/**
 * app 运行时使用的 JSON 文件存储。
 *
 * 写入采用同目录临时文件 + 原子替换，避免进程中断留下半个 JSON。
 * 文件损坏时读取返回空列表，不阻塞 Agent 启动。
 */
class FileTaskCacheStore(
    private val file: File,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    },
) : TaskCacheStore {
    private val lock = Any()

    override fun load(): List<TaskCacheEntry> = synchronized(lock) { readEntries() }

    override fun save(entry: TaskCacheEntry) {
        synchronized(lock) {
            val key = entry.cacheKey()
            val entries = readEntries().filterNot { it.cacheKey() == key } + entry
            writeEntries(entries)
        }
    }

    override fun invalidate(reason: String) {
        synchronized(lock) {
            file.delete()
            File(file.parentFile, file.name + ".tmp").delete()
        }
    }

    override fun all(): List<TaskCacheEntry> = load()

    private fun readEntries(): List<TaskCacheEntry> {
        if (!file.exists() || file.length() > MAX_CACHE_FILE_BYTES) {
            return emptyList()
        }
        return runCatching {
            json.decodeFromString(TaskCacheFile.serializer(), file.readText()).entries
                .filter { it.steps.isNotEmpty() && it.steps.size <= TaskCacheRecorder.MAX_STEPS }
        }.getOrDefault(emptyList())
    }

    private fun writeEntries(entries: List<TaskCacheEntry>) {
        val parent = file.parentFile
        parent?.mkdirs()
        val temp = File(parent, file.name + ".tmp")
        temp.writeText(json.encodeToString(TaskCacheFile.serializer(), TaskCacheFile(entries = entries)))
        try {
            Files.move(
                temp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            Files.move(
                temp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }
}

@Serializable
data class TaskCacheFile(
    val version: Int = 1,
    val entries: List<TaskCacheEntry> = emptyList(),
)

internal fun TaskCacheEntry.cacheKey(): String =
    "$targetPackageName::$normalizedIntent"

/** 缓存文件上限；异常大文件按损坏处理，避免读取时占用过多内存。 */
private const val MAX_CACHE_FILE_BYTES: Long = 1_000_000L
