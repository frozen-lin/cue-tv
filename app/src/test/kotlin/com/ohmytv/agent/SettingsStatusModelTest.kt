package com.ohmytv.agent

import com.ohmytv.core.status.RuntimeStatus
import com.ohmytv.core.status.SettingsStatusPresenter
import com.ohmytv.core.status.StatusLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsStatusModelTest {

    @Test
    fun `设置页展示全部自检项`() {
        val items = SettingsStatusPresenter.present(
            RuntimeStatus(
                shizukuState = "ready",
                accessibilityEnabled = true,
                targetAppDetected = true,
                targetAppPackageName = "com.huawei.himovceie",
                targetAppVersion = "5.0.46",
                tvIp = "192.168.1.5",
                llmConfigured = true,
                llmMaskedApiKey = "tes****1234",
                agentAvailable = true,
                taskState = "idle",
                serverRunning = true,
            ),
        )

        val labels = items.map { it.label }
        assertTrue(labels.containsAll(listOf("Shizuku", "无障碍", "目标应用", "电视 IP", "LLM 配置", "Agent", "服务", "当前任务")))
        assertEquals(StatusLevel.OK, items.first { it.label == "Shizuku" }.level)
        assertEquals(StatusLevel.OK, items.first { it.label == "目标应用" }.level)
        assertTrue(items.first { it.label == "目标应用" }.value.contains("5.0.46"))
    }

    @Test
    fun `未配置时 LLM 和 Agent 显示错误`() {
        val items = SettingsStatusPresenter.present(RuntimeStatus())

        assertEquals(StatusLevel.ERROR, items.first { it.label == "LLM 配置" }.level)
        assertEquals(StatusLevel.ERROR, items.first { it.label == "Agent" }.level)
        assertTrue(items.first { it.label == "LLM 配置" }.value.contains("未配置"))
    }
}
