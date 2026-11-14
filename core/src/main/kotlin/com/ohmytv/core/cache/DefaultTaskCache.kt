package com.ohmytv.core.cache

import com.ohmytv.core.time.Clock
import java.util.logging.Logger

/**
 * AgentLoop 使用的成功路径缓存入口。
 *
 * 默认实现 [NoOpTaskCache] 不做任何缓存，保持既有行为；
 * app 运行时注入 [DefaultTaskCache]。
 */
interface TaskCache {
    fun lookup(intent: String, environment: TaskCacheEnvironment): TaskCacheMatch?

    fun record(entry: TaskCacheEntry)

    fun markFailure(entry: TaskCacheEntry)

    fun invalidate(reason: String)
}

/** 空实现：不匹配、不保存、不失效。 */
object NoOpTaskCache : TaskCache {
    override fun lookup(intent: String, environment: TaskCacheEnvironment): TaskCacheMatch? = null

    override fun record(entry: TaskCacheEntry) = Unit

    override fun markFailure(entry: TaskCacheEntry) = Unit

    override fun invalidate(reason: String) = Unit
}

/**
 * 基于 [TaskCacheStore] 和 [TaskCacheMatcher] 的默认缓存实现。
 *
 * 日志只记录命中、回退和失效原因，不记录用户原文、播放地址或令牌。
 */
class DefaultTaskCache(
    private val store: TaskCacheStore,
    private val matcher: TaskCacheMatcher = TaskCacheMatcher(),
    private val clock: Clock,
    private val onEvent: (TaskCacheEvent) -> Unit = {},
) : TaskCache {
    private val logger: Logger = Logger.getLogger(DefaultTaskCache::class.java.name)

    override fun lookup(intent: String, environment: TaskCacheEnvironment): TaskCacheMatch? {
        val entries = runCatching { store.all() }.getOrElse {
            logger.warning("读取成功路径缓存失败：${it.message}")
            return null
        }
        val match = matcher.match(intent, entries, environment)
        if (match != null) {
            onEvent(TaskCacheEvent.Hit(match.score))
            logger.info("快路径命中，相似度=${"%.2f".format(match.score)}")
            val updated = match.entry.copy(
                successCount = match.entry.successCount + 1,
                updatedAt = clock.nowMillis(),
            )
            runCatching { store.save(updated) }
                .onFailure { logger.warning("更新缓存成功次数失败：${it.message}") }
            return match.copy(entry = updated)
        }
        val staleReason = staleReason(intent, entries, environment)
        if (staleReason != null) {
            runCatching { store.invalidate(staleReason) }
                .onFailure { logger.warning("清空失效缓存失败：${it.message}") }
            onEvent(TaskCacheEvent.Invalidated(staleReason))
            logger.info("快路径缓存失效：$staleReason")
        }
        return null
    }

    override fun record(entry: TaskCacheEntry) {
        runCatching {
            val existing = store.all().firstOrNull { it.cacheKey() == entry.cacheKey() }
            val now = clock.nowMillis()
            val saved = if (existing != null) {
                entry.copy(
                    successCount = existing.successCount + 1,
                    failureCount = existing.failureCount,
                    createdAt = existing.createdAt,
                    updatedAt = now,
                )
            } else {
                entry.copy(successCount = 1, createdAt = now, updatedAt = now)
            }
            store.save(saved)
            onEvent(TaskCacheEvent.Saved(saved.steps.size))
            logger.info("已保存成功路径，步数=${saved.steps.size}")
        }.onFailure {
            // 缓存是优化项，写入失败不能影响任务结果。
            logger.warning("保存成功路径失败：${it.message}")
        }
    }

    override fun markFailure(entry: TaskCacheEntry) {
        runCatching {
            val existing = store.all().firstOrNull { it.cacheKey() == entry.cacheKey() } ?: entry
            store.save(
                existing.copy(
                    failureCount = existing.failureCount + 1,
                    updatedAt = clock.nowMillis(),
                ),
            )
            onEvent(TaskCacheEvent.Fallback("回放失败"))
            logger.info("快路径回放失败，已回退慢路径")
        }.onFailure {
            logger.warning("记录回放失败次数失败：${it.message}")
        }
    }

    override fun invalidate(reason: String) {
        runCatching { store.invalidate(reason) }
            .onFailure { logger.warning("清空缓存失败：${it.message}") }
        onEvent(TaskCacheEvent.Invalidated(reason))
        logger.info("快路径缓存已清空：$reason")
    }

    private fun staleReason(
        intent: String,
        entries: List<TaskCacheEntry>,
        environment: TaskCacheEnvironment,
    ): String? {
        if (entries.isEmpty()) {
            return null
        }
        val current = TaskIntentExtractor.extract(intent)
        val staleEntries = entries.filter { entry ->
            entry.environment().matches(environment).not() &&
                matcher.similarity(current, TaskIntentExtractor.extract(entry.intent)) >=
                matcher.threshold
        }
        if (staleEntries.isEmpty()) {
            return null
        }
        // 只在全部条目都已过期时清空，避免一条过期条目误伤其他意图的缓存。
        if (staleEntries.size < entries.size) {
            return null
        }
        val stale = staleEntries.first()
        return when {
            stale.pluginId != environment.pluginId ->
                "目标应用插件已变化"

            stale.targetAppVersion != environment.targetAppVersion ->
                "目标应用版本已变化"

            stale.uiFingerprint != environment.uiFingerprint ->
                "界面指纹已变化"

            stale.screenWidth != environment.screenWidth ||
                stale.screenHeight != environment.screenHeight ->
                "屏幕尺寸已变化"

            else -> "运行环境已变化"
        }
    }
}
