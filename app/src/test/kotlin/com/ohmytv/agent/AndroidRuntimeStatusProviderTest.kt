package com.ohmytv.agent

import com.ohmytv.core.device.ShizukuState
import com.ohmytv.core.net.LanIpProvider
import com.ohmytv.core.settings.AppPackageProvider
import com.ohmytv.core.settings.InstalledApp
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

    private val installed = mapOf(
        "com.huawei.himovceie" to InstalledApp(
            packageName = "com.huawei.himovceie",
            versionName = "5.0.46",
            versionCode = 50046L,
        ),
    )

    @Test
    fun `汇总包名版本网络与任务状态`() {
        val clock = FakeClock()
        val controller = controller(clock)
        controller.updateTaskStatus("running", "第 2 步")
        val provider = provider(
            packages = installed,
            controller = controller,
            settings = LlmSettings("https://api.example.com/v1", "secret-key", "model-a"),
            clock = clock,
        )

        val status = provider.snapshot()

        assertTrue(status.targetAppDetected)
        assertEquals("com.huawei.himovceie", status.targetAppPackageName)
        assertEquals("5.0.46", status.targetAppVersion)
        assertEquals("com.huawei.himovceie", status.targetAppActivePackageName)
        assertEquals("192.168.1.9", status.tvIp)
        assertTrue(status.accessibilityEnabled)
        assertEquals("ready", status.shizukuState)
        assertTrue(status.llmConfigured)
        assertEquals("running", status.taskState)
        assertEquals("第 2 步", status.taskDetail)
        assertTrue(status.agentAvailable)
        assertTrue(status.serverRunning)
    }

    @Test
    fun `检测不到影视仓时标记未检测到`() {
        val provider = provider(
            packages = emptyMap(),
            controller = null,
            settings = null,
        )

        val status = provider.snapshot()

        assertFalse(status.targetAppDetected)
        assertNull(status.targetAppPackageName)
        assertNull(status.targetAppActivePackageName)
        assertFalse(status.agentAvailable)
        assertEquals("idle", status.taskState)
    }

    @Test
    fun `控制器读取失败时仍返回基础状态`() {
        val clock = FakeClock()
        val provider = AndroidRuntimeStatusProvider(
            packageProvider = object : AppPackageProvider {
                override fun installedApp(packageName: String): InstalledApp? = null
            },
            accessibilityEnabledProvider = { false },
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

    private fun controller(clock: FakeClock): TvAgentController = TvAgentController(
        clock = clock,
        config = TvAgentConfig(targetPackageName = "com.huawei.himovceie"),
        deviceGateway = FakeDeviceGateway(),
        llmClient = FakeLlm(),
    )

    private fun provider(
        packages: Map<String, InstalledApp>,
        controller: TvAgentController?,
        settings: LlmSettings?,
        clock: FakeClock = FakeClock(),
    ): AndroidRuntimeStatusProvider = AndroidRuntimeStatusProvider(
        packageProvider = object : AppPackageProvider {
            override fun installedApp(packageName: String): InstalledApp? = packages[packageName]
        },
        accessibilityEnabledProvider = { true },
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
