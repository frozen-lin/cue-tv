package com.ohmytv.agent.audit

import com.ohmytv.core.audit.AuditEvent
import com.ohmytv.core.audit.AuditLogger
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * JSON Lines 审计日志。
 *
 * 写入在单线程后台队列中完成，不阻塞 Agent 主流程；
 * 队列满、文件不可写等异常都被吞掉，绝不影响任务执行。
 * 每行文本在写入前统一脱敏。
 */
class FileAuditLogger(
    private val file: File,
    queueCapacity: Int = DEFAULT_QUEUE_CAPACITY,
) : AuditLogger, Closeable {

    private val writeLock = Any()

    private val executor = ThreadPoolExecutor(
        1,
        1,
        0L,
        TimeUnit.MILLISECONDS,
        LinkedBlockingQueue(queueCapacity),
        { runnable ->
            Thread(runnable, "tv-audit-${THREAD_COUNTER.incrementAndGet()}").apply {
                isDaemon = true
            }
        },
        ThreadPoolExecutor.DiscardPolicy(),
    )

    override fun log(event: AuditEvent) {
        val line = toJsonLine(event.redacted())
        try {
            executor.execute { append(line) }
        } catch (_: RejectedExecutionException) {
            // 已关闭或队列拒绝时直接丢弃，不阻塞调用方。
        }
    }

    /** 等待已排队的写入完成；仅用于测试和诊断。 */
    fun awaitIdle(timeoutMs: Long = DEFAULT_AWAIT_TIMEOUT_MS): Boolean {
        val latch = CountDownLatch(1)
        return try {
            executor.execute { latch.countDown() }
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            false
        }
    }

    override fun close() {
        executor.shutdown()
        try {
            executor.awaitTermination(CLOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun append(line: String) {
        synchronized(writeLock) {
            try {
                file.parentFile?.mkdirs()
                FileOutputStream(file, true).use { stream ->
                    stream.write((line + "\n").toByteArray(StandardCharsets.UTF_8))
                    stream.flush()
                    stream.fd.sync()
                }
            } catch (_: Exception) {
                // 审计写入失败不影响任务；不记录失败细节，避免递归写日志。
            }
        }
    }

    private fun toJsonLine(event: AuditEvent): String = buildJsonObject {
        put("timestampMs", event.timestampMs)
        put("path", event.path.name.lowercase())
        put("type", event.type.name.lowercase())
        event.step?.let { put("step", it) }
        event.tool?.let { put("tool", it) }
        event.argumentsSummary?.let { put("argumentsSummary", it) }
        event.resultSummary?.let { put("resultSummary", it) }
        event.success?.let { put("success", it) }
        event.confirmationId?.let { put("confirmationId", it) }
        event.detail?.let { put("detail", it) }
    }.toString()

    private companion object {
        const val DEFAULT_QUEUE_CAPACITY: Int = 1_024
        const val DEFAULT_AWAIT_TIMEOUT_MS: Long = 2_000L
        const val CLOSE_TIMEOUT_SECONDS: Long = 2L
        val THREAD_COUNTER = AtomicInteger(0)
    }
}
