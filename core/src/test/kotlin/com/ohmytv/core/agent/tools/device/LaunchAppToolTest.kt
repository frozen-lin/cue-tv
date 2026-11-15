package com.ohmytv.core.agent.tools.device

import com.ohmytv.core.agent.StubDevice
import com.ohmytv.core.agent.tools.LaunchTracker
import com.ohmytv.core.device.EmptyInstalledAppsProvider
import com.ohmytv.core.device.InstalledAppsProvider
import com.ohmytv.core.device.LaunchableApp
import com.ohmytv.core.device.Observation
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LaunchAppToolTest {

    private val apps = InstalledAppsProvider {
        listOf(
            LaunchableApp("云视听", "com.ktcp.video"),
            LaunchableApp("云视听极光", "com.ktcp.video.aurora"),
            LaunchableApp("影视仓", "com.huawei.himovceie"),
        )
    }

    private fun tool(
        device: StubDevice = StubDevice(),
        installedApps: InstalledAppsProvider = apps,
        tracker: LaunchTracker = LaunchTracker(),
    ): LaunchAppTool = LaunchAppTool(
        device = device,
        deniedLaunchPackages = setOf("com.evil.app"),
        installedApps = installedApps,
        launches = tracker,
    )

    @Test
    fun `按显示名完全匹配启动应用`() = runTest {
        val device = StubDevice(foregroundPackageValue = "com.huawei.himovceie")

        val result = tool(device).execute(
            buildJsonObject { put("appName", "影视仓") },
            Observation(),
        )

        assertTrue(result.success)
        assertTrue(device.actions.contains("launch:com.huawei.himovceie"))
    }

    @Test
    fun `应用名部分匹配且唯一时直接启动`() = runTest {
        val device = StubDevice(foregroundPackageValue = "com.huawei.himovceie")

        val result = tool(device).execute(
            buildJsonObject { put("appName", "影视") },
            Observation(),
        )

        assertTrue(result.success)
        assertTrue(device.actions.contains("launch:com.huawei.himovceie"))
    }

    @Test
    fun `应用名匹配到多个应用时要求用包名`() = runTest {
        val result = tool().execute(
            buildJsonObject { put("appName", "云视") },
            Observation(),
        )

        assertFalse(result.success)
        assertTrue(result.summary.contains("多个应用"))
        assertTrue(result.summary.contains("com.ktcp.video"))
    }

    @Test
    fun `没有清单时提示改用包名`() = runTest {
        val result = tool(installedApps = EmptyInstalledAppsProvider).execute(
            buildJsonObject { put("appName", "影视仓") },
            Observation(),
        )

        assertFalse(result.success)
        assertTrue(result.summary.contains("packageName"))
    }

    @Test
    fun `启动后前台不是目标应用时判失败`() = runTest {
        val device = StubDevice(foregroundPackageValue = "com.huawei.himovceie")

        val matched = tool(device).execute(
            buildJsonObject { put("appName", "影视仓") },
            Observation(),
        )
        val mismatched = tool(device).execute(
            buildJsonObject { put("packageName", "com.ktcp.video.aurora") },
            Observation(),
        )

        assertTrue(matched.success)
        assertFalse(mismatched.success)
        assertTrue(mismatched.summary.contains("com.huawei.himovceie"))
    }

    @Test
    fun `无法读取前台时保留成功但提示未确认`() = runTest {
        val device = StubDevice(foregroundPackageValue = null)

        val result = tool(device).execute(
            buildJsonObject { put("appName", "影视仓") },
            Observation(packageName = null),
        )

        assertTrue(result.success)
        assertTrue(result.summary.contains("未能确认前台应用"))
    }

    @Test
    fun `启动成功后记录到追踪器`() = runTest {
        val tracker = LaunchTracker()
        val device = StubDevice(foregroundPackageValue = "com.huawei.himovceie")

        tool(device, tracker = tracker).execute(
            buildJsonObject { put("appName", "影视仓") },
            Observation(),
        )

        assertEquals("com.huawei.himovceie", tracker.lastPackage())
    }

    @Test
    fun `黑名单包名仍然拒绝启动`() = runTest {
        val device = StubDevice()

        val result = tool(device).execute(
            buildJsonObject { put("packageName", "com.evil.app") },
            Observation(),
        )

        assertFalse(result.success)
        assertTrue(result.summary.contains("黑名单"))
        assertFalse(device.actions.any { it.startsWith("launch:") })
    }
}
