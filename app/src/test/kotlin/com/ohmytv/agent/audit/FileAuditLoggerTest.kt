package com.ohmytv.agent.audit

import com.ohmytv.core.audit.AuditEvent
import com.ohmytv.core.audit.AuditEventType
import com.ohmytv.core.audit.AuditPath
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FileAuditLoggerTest {

    @Test
    fun `写入 JSON Lines 并对文本脱敏`() {
        val dir = Files.createTempDirectory("audit-test").toFile()
        val file = File(dir, "audit.jsonl")
        val logger = FileAuditLogger(file)

        logger.log(
            AuditEvent(
                timestampMs = 100L,
                path = AuditPath.SLOW,
                type = AuditEventType.ACTION,
                step = 1,
                tool = "tap",
                argumentsSummary = "session_token=abc123",
                resultSummary = "已点击",
                success = true,
                detail = "api_key=FAKE_API_KEY_VALUE",
            ),
        )
        logger.log(
            AuditEvent(
                timestampMs = 101L,
                path = AuditPath.FAST,
                type = AuditEventType.TASK_END,
                resultSummary = "完成",
                success = true,
            ),
        )

        assertTrue(logger.awaitIdle())
        val lines = file.readLines()
        assertEquals(2, lines.size)
        assertTrue(lines[0].contains("\"type\":\"action\""))
        assertTrue(lines[0].contains("\"path\":\"slow\""))
        assertFalse(lines[0].contains("abc123"))
        assertFalse(lines[0].contains("FAKE_API_KEY_VALUE"))
        assertTrue(lines[1].contains("\"path\":\"fast\""))

        logger.close()
        dir.deleteRecursively()
    }

    @Test
    fun `写入失败不影响调用方`() {
        val dir = Files.createTempDirectory("audit-test").toFile()
        val logger = FileAuditLogger(dir)

        logger.log(
            AuditEvent(
                timestampMs = 1L,
                path = AuditPath.SYSTEM,
                type = AuditEventType.ERROR,
                resultSummary = "写入失败测试",
            ),
        )

        assertTrue(logger.awaitIdle())
        logger.close()
        dir.deleteRecursively()
    }
}
