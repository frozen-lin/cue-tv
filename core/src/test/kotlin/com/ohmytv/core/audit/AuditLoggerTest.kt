package com.ohmytv.core.audit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AuditLoggerTest {

    @Test
    fun `内存审计记录动作和结果`() {
        val logger = InMemoryAuditLogger()

        logger.log(
            AuditEvent(
                timestampMs = 100L,
                path = AuditPath.SLOW,
                type = AuditEventType.ACTION,
                step = 2,
                tool = "tap",
                argumentsSummary = """{"nodeId":"0.1"}""",
                resultSummary = "已点击节点 0.1",
                success = true,
            ),
        )

        val event = logger.events().single()
        assertEquals(AuditPath.SLOW, event.path)
        assertEquals(AuditEventType.ACTION, event.type)
        assertEquals(2, event.step)
        assertEquals("tap", event.tool)
        assertTrue(event.success == true)
    }

    @Test
    fun `审计文本统一脱敏`() {
        val logger = InMemoryAuditLogger()

        logger.log(
            AuditEvent(
                timestampMs = 100L,
                path = AuditPath.SLOW,
                type = AuditEventType.ERROR,
                tool = "play",
                argumentsSummary = "session_token=abc123",
                resultSummary = "http://cdn.example.com/a.m3u8",
                detail = "api_key=FAKE_API_KEY_VALUE 配对令牌: " + "PAIRING" + "TOKEN",
            ),
        )

        val event = logger.events().single()
        assertFalse(event.argumentsSummary.orEmpty().contains("abc123"))
        assertFalse(event.resultSummary.orEmpty().contains("cdn.example.com"))
        assertFalse(event.detail.orEmpty().contains("FAKE_API_KEY_VALUE"))
        assertFalse(event.detail.orEmpty().contains("PAIRINGTOKEN"))
    }

    @Test
    fun `Noop 审计不会抛错`() {
        NoopAuditLogger.log(
            AuditEvent(
                timestampMs = 0L,
                path = AuditPath.SYSTEM,
                type = AuditEventType.TASK_START,
            ),
        )
    }
}
