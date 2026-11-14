package com.ohmytv.core.apps.tvbox

import com.ohmytv.core.apps.TvAppPlugin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TvBoxPluginTest {

    @Test
    fun `包名候选与搜索端口由插件自持`() {
        val plugin = TvBoxPlugin()

        assertEquals(
            listOf("com.huawei.himovceie", "com.github.tvbox.osc", "com.fongmi.android.tv"),
            plugin.packageCandidates,
        )
        assertEquals(9978, plugin.searchPort)
    }

    @Test
    fun `未声明搜索能力时端口为空`() {
        val plugin = object : TvAppPlugin {
            override val id: String = "generic"
            override val displayName: String = "通用应用"
            override val packageCandidates: List<String> = listOf("com.example.app")
        }

        assertNull(plugin.searchPort)
    }
}
