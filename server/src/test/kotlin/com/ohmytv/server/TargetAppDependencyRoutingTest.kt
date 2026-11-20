package com.ohmytv.server

import com.ohmytv.core.apps.ActiveAppPlugin
import com.ohmytv.core.apps.DefaultAppStore
import com.ohmytv.core.apps.TargetAppServices
import com.ohmytv.core.apps.TargetAppServicesProvider
import com.ohmytv.core.apps.TvAppPlugin
import com.ohmytv.core.playback.PlaybackOrchestratorPort
import com.ohmytv.core.playback.PlaybackRequest
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.core.playback.PlaybackStep
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.search.SearchOutcome
import com.ohmytv.testkit.FakeClock
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TargetAppDependencyRoutingTest {

    private class FakePlugin(
        override val id: String,
        private val packageName: String,
    ) : TvAppPlugin {
        override val displayName: String = id
        override val packageCandidates: List<String> = listOf(packageName)
        override val supportsDeterministicPlayback: Boolean = true
    }

    private fun active(id: String): ActiveAppPlugin = ActiveAppPlugin(
        FakePlugin(id, "com.fake.$id"),
        "com.fake.$id",
        "1.0",
    )

    private fun searchGateway(id: String) = object : SearchGateway {
        override suspend fun search(keyword: String): SearchOutcome =
            SearchOutcome(success = true, message = id)
    }

    private fun playbackPort(id: String) = object : PlaybackOrchestratorPort {
        override suspend fun play(
            request: PlaybackRequest,
            cachedSearch: com.ohmytv.core.search.SearchOutcome?,
            isActive: () -> Boolean,
            onProgress: suspend (com.ohmytv.core.playback.PlaybackProgress) -> Unit,
        ): PlaybackResult = PlaybackResult(success = true, step = PlaybackStep.DONE, title = id)
    }

    @Test
    fun `默认应用切换后按目标插件取搜索与起播依赖`() = runTest {
        val first = active("first")
        val second = active("second")
        val firstSearch = searchGateway("first")
        val secondSearch = searchGateway("second")
        val controller = TvAgentController(
            clock = FakeClock(),
            config = TvAgentConfig(),
            defaultAppStore = DefaultAppStore.InMemory().apply { save("second") },
            installedAppPluginsProvider = { listOf(first, second) },
            targetAppServicesProvider = object : TargetAppServicesProvider {
                override fun servicesFor(pluginId: String?) = when (pluginId) {
                    "first" -> TargetAppServices(firstSearch, playbackPort("first"))
                    "second" -> TargetAppServices(secondSearch, playbackPort("second"))
                    else -> TargetAppServices()
                }
            },
        )

        assertEquals("second", controller.defaultAppResolution().targetPlugin?.plugin?.id)
        assertSame(secondSearch, controller.searchGatewayFor(null))
        val result = controller.playbackRunnerFor(null)?.play(PlaybackRequest(keyword = "庆余年")) { true }
        assertEquals("second", result?.title)
        assertNull(controller.playbackRunnerFor("unsupported"))
    }

    @Test
    fun `全部插件卸载后保留选择且不复用启动期依赖`() = runTest {
        val fixedSearch = searchGateway("fixed")
        val controller = TvAgentController(
            clock = FakeClock(),
            config = TvAgentConfig(),
            searchGateway = fixedSearch,
            playbackOrchestratorPort = playbackPort("fixed"),
            defaultAppStore = DefaultAppStore.InMemory().apply { save("first") },
            activeAppPlugin = active("first").plugin,
            activeAppPlugins = listOf(active("first")),
            installedAppPluginsProvider = { emptyList() },
        )

        val resolution = controller.defaultAppResolution()
        assertEquals("first", resolution.defaultAppId)
        assertFalse(resolution.defaultAppInstalled)
        assertNull(resolution.targetPlugin)
        assertNull(controller.searchGatewayFor(null))
        assertNull(controller.playbackRunnerFor(null))
        assertTrue(controller.installedAppPlugins().isEmpty())
    }
}
