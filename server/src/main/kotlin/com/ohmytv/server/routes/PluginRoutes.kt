package com.ohmytv.server.routes

import com.ohmytv.core.apps.TvAppPlugin
import com.ohmytv.server.TvAgentConfig
import com.ohmytv.server.TvAgentController
import com.ohmytv.server.support.authorizeProtectedRequest
import com.ohmytv.server.support.respondJson
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable

/** 激活插件的公开信息；不包含包名、端口等身份知识。 */
@Serializable
internal data class ActivePluginDto(
    val id: String,
    val displayName: String,
    val icon: String? = null,
    val capabilities: List<String> = emptyList(),
)

/** 插件能力下发响应；未激活时 [plugin] 为空，通用层仍完全可用。 */
@Serializable
internal data class PluginStateDto(
    val active: Boolean,
    val plugin: ActivePluginDto? = null,
)

/**
 * 插件能力下发接口。
 *
 * 网页按激活插件渲染特性区块（搜索、起播、换源、启动目标应用），
 * 未激活时不返回插件块。与配置、模型接口共用局域网、同源、会话和限流校验。
 */
internal fun Route.installPluginRoutes(controller: TvAgentController, config: TvAgentConfig) {
    get("/api/plugin") {
        if (!call.authorizeProtectedRequest(controller, config)) {
            return@get
        }
        call.respondJson(HttpStatusCode.OK, controller.activeAppPlugin.toStateDto())
    }
}

private fun TvAppPlugin?.toStateDto(): PluginStateDto =
    if (this == null) {
        PluginStateDto(active = false)
    } else {
        PluginStateDto(
            active = true,
            plugin = ActivePluginDto(
                id = id,
                displayName = displayName,
                icon = icon,
                capabilities = capabilities.map { it.id },
            ),
        )
    }
