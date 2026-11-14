package com.ohmytv.agent

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class TvAgentRuntimeTest {

    @Test
    fun `未初始化时返回默认配置且控制器不可访问`() {
        // 默认配置不写死目标包名，运行时才从激活插件注入。
        assertEquals("", TvAgentRuntime.config.targetPackageName)
        assertFalse(TvAgentRuntime.isServerRunning())
        TvAgentRuntime.stopServer()
        TvAgentRuntime.setVisionClient(null)
        assertFailsWith<IllegalStateException> { TvAgentRuntime.controller }
    }
}
