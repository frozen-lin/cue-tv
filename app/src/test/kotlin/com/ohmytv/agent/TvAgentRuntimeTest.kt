package com.ohmytv.agent

import com.ohmytv.core.settings.TargetAppDetector
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class TvAgentRuntimeTest {

    @Test
    fun `未初始化时返回默认配置且控制器不可访问`() {
        assertEquals(
            TargetAppDetector.DEFAULT_CANDIDATES.first(),
            TvAgentRuntime.config.targetPackageName,
        )
        assertFalse(TvAgentRuntime.isServerRunning())
        TvAgentRuntime.stopServer()
        TvAgentRuntime.setVisionClient(null)
        assertFailsWith<IllegalStateException> { TvAgentRuntime.controller }
    }
}
