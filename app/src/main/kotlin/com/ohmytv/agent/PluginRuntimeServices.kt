package com.ohmytv.agent

import com.ohmytv.core.apps.ActiveAppPlugin
import com.ohmytv.core.apps.TargetAppServices
import com.ohmytv.core.apps.TargetAppServicesProvider
import com.ohmytv.core.apps.tvbox.search.DefaultSearchBaseUrlProvider
import com.ohmytv.core.apps.tvbox.search.RemoteThenUiSearchGateway
import com.ohmytv.core.apps.tvbox.search.SearchUiFallback
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.net.NetworkAddress
import com.ohmytv.core.playback.PlaybackDependencies
import com.ohmytv.core.search.HttpUrlConnectionSearchTransport
import com.ohmytv.server.support.RealClock
import com.ohmytv.server.TvAgentConfig
import java.util.concurrent.ConcurrentHashMap

/**
 * 按目标插件惰性构造搜索与起播依赖。
 *
 * 只有已安装且声明确定性起播编排的插件才进入缓存；显式指定的其他插件
 * 仍由自己的专属工具处理，不在这里生成通用搜索或编排。
 */
class PluginRuntimeServices(
    private val installedPluginsProvider: () -> List<ActiveAppPlugin>,
    private val baseConfig: TvAgentConfig,
    private val device: DeviceGateway,
) : TargetAppServicesProvider {

    private val cache = ConcurrentHashMap<String, TargetAppServices>()

    override fun servicesFor(pluginId: String?): TargetAppServices {
        if (pluginId.isNullOrBlank()) {
            return TargetAppServices()
        }
        cache[pluginId]?.let { return it }
        val installed = installedPluginsProvider().firstOrNull { active ->
            active.plugin.id == pluginId && active.plugin.supportsDeterministicPlayback
        } ?: return TargetAppServices()
        return synchronized(cache) {
            cache.getOrPut(pluginId) { build(installed) }
        }
    }

    private fun build(installed: ActiveAppPlugin): TargetAppServices {
        val config = baseConfig.copy(
            targetPackageName = installed.packageName,
            remoteSearchPort = installed.plugin.searchPort ?: 0,
        )
        val searchGateway = RemoteThenUiSearchGateway(
            transport = HttpUrlConnectionSearchTransport(),
            baseUrlProvider = DefaultSearchBaseUrlProvider(config.remoteSearchPort) {
                NetworkAddress.findLanIpv4()
            },
            deviceGateway = device,
            uiSearch = SearchUiFallback(device, installed.packageName),
        )
        val orchestrator = installed.plugin.playbackOrchestratorPort(
            PlaybackDependencies(
                device = device,
                searchGateway = searchGateway,
                clock = RealClock(),
                targetPackageName = installed.packageName,
            ),
        ) ?: return TargetAppServices()
        return TargetAppServices(searchGateway, orchestrator)
    }
}
