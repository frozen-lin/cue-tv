package com.ohmytv.core.audit

import com.ohmytv.core.device.SensitiveTextRedactor

/** 执行路径：快路径、慢路径或系统事件。 */
enum class AuditPath {
    FAST,
    SLOW,
    SYSTEM,
}

/** 审计事件类型。 */
enum class AuditEventType {
    TASK_START,
    TASK_END,
    ACTION,
    CONFIRM_REQUEST,
    CONFIRM_RESULT,
    ERROR,
    POPUP_CLOSED,
    /** 设备配对成功：写入设备名与来源地址，便于电视主人核对谁配了对。 */
    DEVICE_PAIRED,
    /** 设备被移除：电视端主动移除或超出上限被淘汰，两种原因写在 detail。 */
    DEVICE_REMOVED,
    /** 任务被取消：任一已配对设备或电视本地都能取消，detail 记录取消者。 */
    TASK_CANCELLED,
}

/**
 * 一条审计记录。
 *
 * 所有文本字段在写入日志前统一经过 [SensitiveTextRedactor]；
 * 调用方不应把未脱敏的原文交给日志实现。
 */
data class AuditEvent(
    val timestampMs: Long,
    val path: AuditPath,
    val type: AuditEventType,
    val step: Int? = null,
    val tool: String? = null,
    val argumentsSummary: String? = null,
    val resultSummary: String? = null,
    val success: Boolean? = null,
    val confirmationId: String? = null,
    val detail: String? = null,
) {
    /** 返回脱敏后的副本；日志实现必须写入该副本。 */
    fun redacted(): AuditEvent = copy(
        tool = SensitiveTextRedactor.redact(tool),
        argumentsSummary = SensitiveTextRedactor.redact(argumentsSummary),
        resultSummary = SensitiveTextRedactor.redact(resultSummary),
        confirmationId = SensitiveTextRedactor.redact(confirmationId),
        detail = SensitiveTextRedactor.redact(detail),
    )
}

/** 审计日志接口；实现不得阻塞 Agent 主流程。 */
interface AuditLogger {
    fun log(event: AuditEvent)
}

/** 默认实现：不记录任何内容。 */
object NoopAuditLogger : AuditLogger {
    override fun log(event: AuditEvent) = Unit
}

/** 内存审计，用于测试和离线验证。 */
class InMemoryAuditLogger(private val maxEvents: Int = 1_000) : AuditLogger {
    private val lock = Any()
    private val stored = ArrayDeque<AuditEvent>()

    override fun log(event: AuditEvent) {
        synchronized(lock) {
            stored.addLast(event.redacted())
            while (stored.size > maxEvents) {
                stored.removeFirst()
            }
        }
    }

    /** 已记录的脱敏事件快照，按写入顺序排列。 */
    fun events(): List<AuditEvent> = synchronized(lock) { stored.toList() }

    fun clear() {
        synchronized(lock) { stored.clear() }
    }
}
