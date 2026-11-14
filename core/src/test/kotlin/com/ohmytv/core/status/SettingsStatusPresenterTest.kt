package com.ohmytv.core.status

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsStatusPresenterTest {

    @Test
    fun `全部就绪时状态为绿色`() {
        val items = SettingsStatusPresenter.present(
            RuntimeStatus(
                shizukuState = "ready",
                accessibilityEnabled = true,
                targetAppDetected = true,
                targetAppPackageName = "com.huawei.himovceie",
                targetAppVersion = "5.0.46",
                tvIp = "192.168.1.5",
                llmConfigured = true,
                llmMaskedApiKey = "sk-****1234",
                agentAvailable = true,
                taskState = "idle",
            ),
        )

        assertEquals(StatusLevel.OK, item(items, "Shizuku").level)
        assertEquals(StatusLevel.OK, item(items, "无障碍").level)
        assertEquals(StatusLevel.OK, item(items, "目标应用").level)
        assertEquals(StatusLevel.OK, item(items, "LLM 配置").level)
        assertEquals(StatusLevel.OK, item(items, "Agent").level)
        assertTrue(item(items, "目标应用").value.contains("5.0.46"))
        assertTrue(item(items, "LLM 配置").value.contains("sk-****1234"))
    }

    @Test
    fun `Shizuku 未运行时提示重新激活命令`() {
        val items = SettingsStatusPresenter.present(
            RuntimeStatus(shizukuState = "not_running", tvIp = "192.168.1.5"),
        )

        val shizuku = item(items, "Shizuku")
        assertEquals(StatusLevel.WARN, shizuku.level)
        assertTrue(shizuku.value.contains("未运行"))
        assertTrue(shizuku.value.contains("adb connect 192.168.1.5:5555"))
    }

    @Test
    fun `缺失配置给出明确提示`() {
        val items = SettingsStatusPresenter.present(RuntimeStatus())

        assertEquals(StatusLevel.WARN, item(items, "无障碍").level)
        assertEquals(StatusLevel.ERROR, item(items, "目标应用").level)
        assertTrue(item(items, "目标应用").value.contains("未检测到"))
        assertEquals(StatusLevel.ERROR, item(items, "LLM 配置").level)
        assertTrue(item(items, "LLM 配置").value.contains("未配置"))
        assertEquals(StatusLevel.ERROR, item(items, "Agent").level)
        assertTrue(item(items, "电视 IP").value.contains("未获取"))
    }

    @Test
    fun `检测包名与当前控制目标不一致时提示重启`() {
        val items = SettingsStatusPresenter.present(
            RuntimeStatus(
                targetAppDetected = true,
                targetAppPackageName = "com.github.tvbox.osc",
                targetAppVersion = "2.0.0",
                targetAppActivePackageName = "com.huawei.himovceie",
            ),
        )

        val target = item(items, "目标应用")
        assertEquals(StatusLevel.WARN, target.level)
        assertTrue(target.value.contains("com.github.tvbox.osc"))
        assertTrue(target.value.contains("com.huawei.himovceie"))
        assertTrue(target.value.contains("重启"))
    }

    @Test
    fun `检测失败时展示回退控制目标`() {
        val items = SettingsStatusPresenter.present(
            RuntimeStatus(
                targetAppDetected = false,
                targetAppActivePackageName = "com.huawei.himovceie",
            ),
        )

        val target = item(items, "目标应用")
        assertEquals(StatusLevel.ERROR, target.level)
        assertTrue(target.value.contains("未检测到"))
        assertTrue(target.value.contains("回退控制目标"))
        assertTrue(target.value.contains("com.huawei.himovceie"))
    }

    @Test
    fun `激活插件显示名替代中性目标应用标签`() {
        val items = SettingsStatusPresenter.present(
            RuntimeStatus(
                targetAppDetected = true,
                targetAppDisplayName = "影视仓",
                targetAppPackageName = "com.huawei.himovceie",
                targetAppVersion = "5.0.46",
            ),
        )

        val target = item(items, "影视仓")
        assertEquals(StatusLevel.OK, target.level)
        assertTrue(target.value.contains("5.0.46"))
    }

    @Test
    fun `未检测到插件时提示使用显示名`() {
        val items = SettingsStatusPresenter.present(
            RuntimeStatus(targetAppDisplayName = "影视仓"),
        )

        val target = item(items, "影视仓")
        assertEquals(StatusLevel.ERROR, target.level)
        assertTrue(target.value.contains("未检测到影视仓"))
    }

    @Test
    fun `任务状态展示运行详情`() {
        val items = SettingsStatusPresenter.present(
            RuntimeStatus(taskState = "running", taskDetail = "第 3 步：observe"),
        )

        val task = item(items, "当前任务")
        assertTrue(task.value.contains("running"))
        assertTrue(task.value.contains("第 3 步"))
    }

    private fun item(items: List<StatusItem>, label: String): StatusItem =
        items.first { it.label == label }
}
