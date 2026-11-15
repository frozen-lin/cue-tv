package com.ohmytv.core.apps

import com.ohmytv.core.settings.AppPackageProvider
import com.ohmytv.core.settings.InstalledApp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppPluginRegistryTest {

    private class FakePlugin(
        override val id: String,
        override val packageCandidates: List<String>,
        override val guide: String? = null,
    ) : TvAppPlugin {
        override val displayName: String = id
    }

    private class FakeProvider(private val installed: Map<String, String>) : AppPackageProvider {
        override fun installedApp(packageName: String): InstalledApp? =
            installed[packageName]?.let { InstalledApp(packageName, it, 1L) }
    }

    @Test
    fun `命中已安装包名时激活对应插件`() {
        val tvbox = FakePlugin("tvbox", listOf("com.huawei.himovceie", "com.github.tvbox.osc"))
        val iqiyi = FakePlugin("iqiyi", listOf("com.qiyi.tv"))
        val registry = AppPluginRegistry(listOf(tvbox, iqiyi))
        val provider = FakeProvider(mapOf("com.qiyi.tv" to "12.0"))

        val active = registry.detectActive(provider)

        assertEquals("iqiyi", active?.plugin?.id)
        assertEquals("com.qiyi.tv", active?.packageName)
        assertEquals("12.0", active?.versionName)
    }

    @Test
    fun `候选包名按顺序命中`() {
        val plugin = FakePlugin("tvbox", listOf("com.huawei.himovceie", "com.github.tvbox.osc"))
        val registry = AppPluginRegistry(listOf(plugin))
        val provider = FakeProvider(
            mapOf("com.huawei.himovceie" to "1.0", "com.github.tvbox.osc" to "2.0"),
        )

        val active = registry.detectActive(provider)

        assertEquals("com.huawei.himovceie", active?.packageName)
    }

    @Test
    fun `检测全部已安装插件且第一个为主插件`() {
        val tvbox = FakePlugin("tvbox", listOf("com.huawei.himovceie"))
        val bili = FakePlugin("xiaodianshi", listOf("com.xiaodianshi.tv.yst"))
        val registry = AppPluginRegistry(listOf(tvbox, bili))
        val provider = FakeProvider(
            mapOf(
                "com.huawei.himovceie" to "5.0.46",
                "com.xiaodianshi.tv.yst" to "1.9.0",
            ),
        )

        val installed = registry.detectInstalled(provider)

        assertEquals(listOf("tvbox", "xiaodianshi"), installed.map { it.plugin.id })
        assertEquals("tvbox", registry.detectActive(provider)?.plugin?.id)
    }

    @Test
    fun `未安装任何插件应用时返回 null`() {
        val registry = AppPluginRegistry(listOf(FakePlugin("tvbox", listOf("com.x"))))
        val provider = FakeProvider(emptyMap())

        assertNull(registry.detectActive(provider))
    }

    @Test
    fun `包信息查询异常时跳过该候选继续检测`() {
        val plugin = FakePlugin("tvbox", listOf("com.a", "com.b"))
        val registry = AppPluginRegistry(listOf(plugin))
        val provider = object : AppPackageProvider {
            override fun installedApp(packageName: String): InstalledApp? =
                if (packageName == "com.a") error("PackageManager died")
                else InstalledApp(packageName, "1.0", 1L)
        }

        val active = registry.detectActive(provider)

        assertEquals("com.b", active?.packageName)
    }

    @Test
    fun `空注册表返回 null`() {
        val registry = AppPluginRegistry(emptyList())

        assertNull(registry.detectActive(FakeProvider(emptyMap())))
    }
}
