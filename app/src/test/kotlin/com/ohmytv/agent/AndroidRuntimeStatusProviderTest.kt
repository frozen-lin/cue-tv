package com.ohmytv.agent

import com.ohmytv.core.apps.ActiveAppPlugin
import com.ohmytv.core.apps.tvbox.TvBoxPlugin
import com.ohmytv.core.device.ShizukuState
import com.ohmytv.core.net.LanIpProvider
import com.ohmytv.core.settings.LlmSettings
import com.ohmytv.server.TvAgentConfig
import com.ohmytv.server.TvAgentController
import com.ohmytv.testkit.FakeClock
import com.ohmytv.testkit.FakeDeviceGateway
import com.ohmytv.testkit.FakeLlm
import com.ohmytv.testkit.InMemorySettingsRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AndroidRuntimeStatusProviderTest {

    private val activePlugin = ActiveAppPlugin(
        plugin = TvBoxPlugin(),
        packageName = "com.huawei.himovceie",
        versionName = "5.0.46",
    )

    @Test
    fun `汇总检测包名版本网络与任务状态`() {
        val clock = FakeClock()
        val controller = controller(clock)
        controller.updateTaskStatus("running", "第 2 步")
        val provider = provider(
            activePlugin = activePlugin,
            controller = controller,
            settings = LlmSettings("https://api.example.com/v1", "secret-key", "model-a"),
            clock = clock,
        )

        val status = provider.snapshot()

        assertTrue(status.targetAppDetected)
        assertEquals("com.huawei.himovceie", status.targetAppPackageName)
        assertEquals("5.0.46", status.targetAppVersion)
        assertEquals("影视仓", status.targetAppDisplayName)
        assertEquals("com.huawei.himovceie", status.targetAppActivePackageName)
        assertEquals("192.168.1.9", status.tvIp)
        assertTrue(status.accessibilityEnabled)
        assertEquals("pip", status.keepAliveMode)
        assertEquals("ready", status.shizukuState)
        assertTrue(status.llmConfigured)
        assertEquals("running", status.taskState)
        assertEquals("第 2 步", status.taskDetail)
        assertTrue(status.agentAvailable)
        assertTrue(status.serverRunning)
    }

    @Test
    fun `未激活插件时标记未检测到`() {
        val provider = provider(
            activePlugin = null,
            controller = null,
            settings = null,
        )

        val status = provider.snapshot()

        assertFalse(status.targetAppDetected)
        assertNull(status.targetAppPackageName)
        assertNull(status.targetAppDisplayName)
        assertNull(status.targetAppActivePackageName)
        assertFalse(status.agentAvailable)
        assertEquals("idle", status.taskState)
    }

    @Test
    fun `控制器读取失败时仍返回基础状态`() {
        val clock = FakeClock()
        val provider = AndroidRuntimeStatusProvider(
            detectionProvider = { null },
            accessibilityEnabledProvider = { false },
            keepAliveStrategy = PipKeepAliveStrategy,
            settingsRepository = InMemorySettingsRepository(null),
            controllerProvider = { error("控制器尚未初始化") },
            shizukuStateProvider = { null },
            lanIpProvider = object : LanIpProvider {
                override fun currentIpv4(): String? = null
            },
            serverRunningProvider = { false },
            clock = { clock.nowMillis() },
        )

        val status = provider.snapshot()

        assertFalse(status.agentAvailable)
        assertFalse(status.accessibilityEnabled)
        assertNull(status.shizukuState)
        assertNull(status.tvIp)
        assertFalse(status.serverRunning)
        assertEquals("idle", status.taskState)
    }

    @Test
    fun `检测结果变化时快照跟随注入值`() {
        var current: ActiveAppPlugin? = null
        val provider = provider(
            activePlugin = null,
            controller = null,
            settings = null,
            detectionProvider = { current },
        )

        assertFalse(provider.snapshot().targetAppDetected)

        // 宿主重新检测后只需更新注入来源，快照立即可读到新结果。
        current = activePlugin
        assertTrue(provider.snapshot().targetAppDetected)
        assertEquals("com.huawei.himovceie", provider.snapshot().targetAppPackageName)
    }

    private fun controller(clock: FakeClock): TvAgentController = TvAgentController(
        clock = clock,
        config = TvAgentConfig(targetPackageName = "com.huawei.himovceie"),
        deviceGateway = FakeDeviceGateway(),
        llmClient = FakeLlm(),
    )

    private fun provider(
        activePlugin: ActiveAppPlugin?,
        controller: TvAgentController?,
        settings: LlmSettings?,
        clock: FakeClock = FakeClock(),
        detectionProvider: () -> ActiveAppPlugin? = { activePlugin },
    ): AndroidRuntimeStatusProvider = AndroidRuntimeStatusProvider(
        detectionProvider = detectionProvider,
        accessibilityEnabledProvider = { true },
        keepAliveStrategy = PipKeepAliveStrategy,
        settingsRepository = InMemorySettingsRepository(settings),
        controllerProvider = { controller },
        shizukuStateProvider = { ShizukuState.READY },
        lanIpProvider = object : LanIpProvider {
            override fun currentIpv4(): String = "192.168.1.9"
        },
        serverRunningProvider = { true },
        clock = { clock.nowMillis() },
    )
}
