package com.ohmytv.core.apps

import com.ohmytv.core.settings.AppPackageProvider
import com.ohmytv.core.settings.InstalledApp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TargetAppResolverTest {

    private class FakePlugin(
        override val id: String,
        override val displayName: String,
        override val packageCandidates: List<String>,
        override val aliases: List<String> = emptyList(),
    ) : TvAppPlugin

    private class FakeProvider(private val installed: Map<String, String>) : AppPackageProvider {
        override fun installedApp(packageName: String): InstalledApp? =
            installed[packageName]?.let { InstalledApp(packageName, it, 1L) }
    }

    private val tvbox = FakePlugin("tvbox", "影视仓", listOf("com.tvbox"))
    private val qigua = FakePlugin("qigua", "银河奇异果", listOf("com.qigua"), listOf("爱奇艺"))
    private val mgtv = FakePlugin("mgtv", "芒果TV", listOf("com.mgtv"))
    private val registry = AppPluginRegistry(listOf(tvbox, qigua, mgtv))
    private val resolver = TargetAppResolver()
    private val installed = registry.detectInstalled(
        FakeProvider(
            mapOf(
                "com.tvbox" to "5.0",
                "com.qigua" to "12.0",
                "com.mgtv" to "9.0",
            ),
        ),
    )

    @Test
    fun `任务未指定应用时走默认应用`() {
        val result = resolver.resolve("播放庆余年", installed, "mgtv")

        assertEquals("mgtv", result.targetPlugin?.plugin?.id)
        assertEquals("com.mgtv", result.targetPackageName)
        assertEquals("芒果TV", result.targetDisplayName)
        assertEquals("mgtv", result.defaultAppId)
        assertTrue(result.defaultAppInstalled)
        assertNull(result.explicitAppId)
    }

    @Test
    fun `显式显示名优先于默认应用`() {
        val result = resolver.resolve("用银河奇异果播放庆余年", installed, "tvbox")

        assertEquals("qigua", result.targetPlugin?.plugin?.id)
        assertEquals("com.qigua", result.targetPackageName)
        assertEquals("qigua", result.explicitAppId)
        assertEquals("tvbox", result.defaultAppId)
    }

    @Test
    fun `受控别名命中已安装插件`() {
        val result = resolver.resolve("用爱奇艺播放庆余年", installed, "tvbox")

        assertEquals("qigua", result.targetPlugin?.plugin?.id)
        assertEquals("qigua", result.explicitAppId)
    }

    @Test
    fun `显式命中与默认应用缺失时仍保留同一默认应用语义`() {
        val partial = registry.detectInstalled(
            FakeProvider(mapOf("com.qigua" to "12.0", "com.mgtv" to "9.0")),
        )

        val result = resolver.resolve("用银河奇异果播放庆余年", partial, "tvbox")

        assertEquals("tvbox", result.defaultAppId)
        assertFalse(result.defaultAppInstalled)
        assertEquals("qigua", result.targetPlugin?.plugin?.id)
        assertEquals("qigua", result.explicitAppId)
    }

    @Test
    fun `未命中显示名或别名时回退默认应用`() {
        val result = resolver.resolve("用不存在的播放器播放庆余年", installed, "mgtv")

        assertEquals("mgtv", result.targetPlugin?.plugin?.id)
        assertNull(result.explicitAppId)
    }

    @Test
    fun `默认应用未安装时保留选择值并回退注册顺位第一个已安装插件`() {
        val partial = registry.detectInstalled(
            FakeProvider(mapOf("com.qigua" to "12.0", "com.mgtv" to "9.0")),
        )

        val result = resolver.resolve("播放庆余年", partial, "tvbox")

        assertEquals("tvbox", result.defaultAppId)
        assertFalse(result.defaultAppInstalled)
        assertEquals("qigua", result.targetPlugin?.plugin?.id)
        assertEquals("com.qigua", result.targetPackageName)
    }

    @Test
    fun `没有已安装插件时安全退化`() {
        val result = resolver.resolve("用影视仓播放庆余年", installed = emptyList(), defaultAppId = null)

        assertNull(result.targetPlugin)
        assertNull(result.targetPackageName)
        assertNull(result.targetDisplayName)
        assertNull(result.defaultAppId)
        assertFalse(result.defaultAppInstalled)
        assertNull(result.explicitAppId)
    }
}
