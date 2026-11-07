package com.ohmytv.agent.settings

import com.ohmytv.core.settings.AppPackageProvider
import com.ohmytv.core.settings.InstalledApp
import com.ohmytv.core.settings.TargetAppDetector
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TargetAppDetectionTest {

    @Test
    fun `使用假 PackageManager 检测已知包名和版本`() {
        val provider = FakePackageProvider(
            mapOf(
                "com.huawei.himovceie" to InstalledApp(
                    packageName = "com.huawei.himovceie",
                    versionName = "5.0.46",
                    versionCode = 50046L,
                ),
            ),
        )

        val detection = TargetAppDetector.detect(provider)

        assertTrue(detection.detected)
        assertEquals("com.huawei.himovceie", detection.packageName)
        assertEquals("5.0.46", detection.versionName)
        assertTrue(detection.message.contains("5.0.46"))
    }

    @Test
    fun `检测不到时给出安装提示而不是要求改代码`() {
        val detection = TargetAppDetector.detect(FakePackageProvider(emptyMap()))

        assertFalse(detection.detected)
        assertTrue(detection.message.contains("未检测到"))
        assertTrue(detection.message.contains("无需修改代码"))
    }

    private class FakePackageProvider(
        private val apps: Map<String, InstalledApp>,
    ) : AppPackageProvider {
        override fun installedApp(packageName: String): InstalledApp? = apps[packageName]
    }
}
