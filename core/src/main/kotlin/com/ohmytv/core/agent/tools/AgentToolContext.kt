package com.ohmytv.core.agent.tools

import com.ohmytv.core.agent.AgentConfig
import com.ohmytv.core.agent.AgentQuestionGate
import com.ohmytv.core.agent.UnavailableQuestionGate
import com.ohmytv.core.apps.TvAppPlugin
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.EmptyInstalledAppsProvider
import com.ohmytv.core.device.InstalledAppsProvider
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.core.playback.PlaybackRunner
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.vision.VisionClient

/**
 * 工具共享的依赖与会话状态。
 *
 * 工具之间只通过本对象共享必要依赖：起播结果由 AgentLoop 持有，
 * 通过 [lastPlayback] 只读暴露给 finish；其余依赖都按工具显式注入。
 */
class AgentToolContext(
    val device: DeviceGateway,
    val search: SearchGateway? = null,
    val playback: PlaybackRunner? = null,
    val config: AgentConfig = AgentConfig(),
    val deniedLaunchPackages: Set<String> = emptySet(),
    /** 已安装可启动应用清单；平台层未注入时 launch_app 只能按包名启动。 */
    val installedApps: InstalledAppsProvider = EmptyInstalledAppsProvider,
    /** 最近一次启动记录；finish 据此校验任务是否真的完成。 */
    val launches: LaunchTracker = LaunchTracker(),
    val isActive: () -> Boolean = { true },
    val vision: VisionClient? = null,
    val questionGate: AgentQuestionGate = UnavailableQuestionGate,
    /** 主插件（提供检索/起播的应用）；用于目标应用信息与缓存环境键。 */
    val activePlugin: TvAppPlugin? = null,
    /** 已安装并可用的全部插件；为空时退化为只有主插件。 */
    activePlugins: List<TvAppPlugin> = emptyList(),
    /** 读取 AgentLoop 当前持有的最近一次起播结果，供 finish 补全摘要。 */
    val lastPlayback: () -> PlaybackResult? = { null },
) {
    /** 当前可用的插件列表，始终包含主插件且不重复。 */
    val plugins: List<TvAppPlugin> =
        (if (activePlugins.isEmpty()) listOfNotNull(activePlugin) else activePlugins)
            .distinctBy { it.id }
}
