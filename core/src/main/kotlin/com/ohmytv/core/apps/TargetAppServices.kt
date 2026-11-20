package com.ohmytv.core.apps

import com.ohmytv.core.playback.PlaybackOrchestratorPort
import com.ohmytv.core.search.SearchGateway

/**
 * 目标应用实际可用的执行依赖。
 *
 * 宿主按需构造搜索与编排，未声明确定性起播的插件返回空服务。
 */
data class TargetAppServices(
    val searchGateway: SearchGateway? = null,
    val playbackOrchestrator: PlaybackOrchestratorPort? = null,
)

/** 按插件 id 惰性提供执行依赖；宿主负责缓存和回收。 */
interface TargetAppServicesProvider {
    fun servicesFor(pluginId: String?): TargetAppServices
}

/** 没有宿主装配时的空实现；旧测试与纯通用 Agent 仍用固定注入的依赖。 */
object NoOpTargetAppServicesProvider : TargetAppServicesProvider {
    override fun servicesFor(pluginId: String?): TargetAppServices = TargetAppServices()
}
