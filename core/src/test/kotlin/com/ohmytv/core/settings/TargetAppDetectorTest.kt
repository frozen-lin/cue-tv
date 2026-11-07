package com.ohmytv.core.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TargetAppDetectorTest {

    @Test
    fun `优先返回已知影视仓包名和版本`() {
        val provider = FakePackageProvider(
            mapOf(
                "com.huawei.himovceie" to InstalledApp("com.huawei.himovceie", "5.0.46", 50046L),
                "com.github.tvbox.osc" to InstalledApp("com.github.tvbox.osc", "2.0.0", 200L),
            ),
        )

        val detection = TargetAppDetector.detect(provider)

        assertTrue(detection.detected)
        assertEquals("com.huawei.himovceie", detection.packageName)
        assertEquals("5.0.46", detection.versionName)
        assertEquals(50046L, detection.versionCode)
        assertTrue(detection.message.contains("5.0.46"))
    }

    @Test
    fun `已知包名不存在时继续检查候选包名`() {
        val provider = FakePackageProvider(
            mapOf("com.github.tvbox.osc" to InstalledApp("com.github.tvbox.osc", "2.0.0", 200L)),
        )

        val detection = TargetAppDetector.detect(provider)

        assertTrue(detection.detected)
        assertEquals("com.github.tvbox.osc", detection.packageName)
    }

    @Test
    fun `检测不到时给出明确提示且不要求改代码`() {
        val detection = TargetAppDetector.detect(FakePackageProvider(emptyMap()))

        assertFalse(detection.detected)
        assertNull(detection.packageName)
        assertNull(detection.versionName)
        assertTrue(detection.message.contains("未检测到"))
        assertTrue(detection.message.contains("重新检测"))
        assertEquals(TargetAppDetector.DEFAULT_CANDIDATES, detection.checkedPackages)
    }

    @Test
    fun `版本号缺失时仍报告已检测`() {
        val provider = FakePackageProvider(
            mapOf("com.huawei.himovceie" to InstalledApp("com.huawei.himovceie", null, 1L)),
        )

        val detection = TargetAppDetector.detect(provider)

        assertTrue(detection.detected)
        assertNull(detection.versionName)
        assertTrue(detection.message.contains("版本未知"))
    }

    private class FakePackageProvider(
        private val installed: Map<String, InstalledApp>,
    ) : AppPackageProvider {
        override fun installedApp(packageName: String): InstalledApp? = installed[packageName]
    }
}
