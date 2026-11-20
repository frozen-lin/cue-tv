package com.ohmytv.server.routes

import com.ohmytv.core.apps.TvAppPlugin
import com.ohmytv.server.TvAgentConfig
import com.ohmytv.server.TvAgentController
import com.ohmytv.server.support.authorizeProtectedRequest
import com.ohmytv.server.support.respondApiError
import com.ohmytv.server.support.respondJson
import com.ohmytv.server.support.routeJson
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.request.receiveText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import kotlinx.serialization.Serializable

/** 插件公开摘要；只包含网页展示所需字段，不包含包名、端口等身份知识。 */
@Serializable
internal data class ActivePluginDto(
    val id: String,
    val displayName: String,
    val icon: String? = null,
    val capabilities: List<String> = emptyList(),
)

/** 插件状态响应；active 指向当前实际使用的目标应用。 */
@Serializable
internal data class PluginStateDto(
    val active: Boolean,
    val plugin: ActivePluginDto? = null,
    val installedPlugins: List<ActivePluginDto> = emptyList(),
    val defaultAppId: String? = null,
    val defaultAppWarning: String? = null,
    /** 已安装但没有确定性起播编排的应用被过滤时的提示。 */
    val candidateNotice: String? = null,
)

/** 默认应用写入请求；只接受插件 id，不接受包名或端口。 */
@Serializable
internal data class DefaultAppRequest(
    val pluginId: String = "",
)

/**
 * 插件状态与默认应用接口。
 *
 * 网页按已安装插件渲染默认应用下拉；读写接口与配置、模型接口共用
 * 局域网、同源、会话和限流校验。
 */
internal fun Route.installPluginRoutes(controller: TvAgentController, config: TvAgentConfig) {
    get("/api/plugin") {
        if (!call.authorizeProtectedRequest(controller, config)) {
            return@get
        }
        call.respondJson(HttpStatusCode.OK, controller.pluginState())
    }

    put("/api/plugin/default-app") {
        if (!call.authorizeProtectedRequest(controller, config)) {
            return@put
        }
        val request = runCatching {
            routeJson.decodeFromString<DefaultAppRequest>(call.receiveText())
        }.getOrNull()
        if (request == null) {
            call.respondApiError(HttpStatusCode.BadRequest, "默认应用请求格式不正确")
            return@put
        }
        if (controller.saveDefaultApp(request.pluginId) == null) {
            call.respondApiError(HttpStatusCode.BadRequest, "所选应用未安装，无法设为默认应用")
            return@put
        }
        call.respondJson(HttpStatusCode.OK, controller.pluginState())
    }
}

/** 只从控制器装配状态构造 DTO；解析与存储都不在路由层重复实现。 */
internal fun TvAgentController.pluginState(): PluginStateDto {
    val resolution = defaultAppResolution()
    val installed = installedAppPlugins()
    val playable = playableInstalledPlugins()
    return PluginStateDto(
        active = resolution.targetPlugin != null,
        plugin = resolution.targetPlugin?.plugin?.toStateDto(),
        installedPlugins = playable.map { it.plugin.toStateDto() },
        defaultAppId = resolution.defaultAppId,
        defaultAppWarning = if (resolution.defaultAppId != null && !resolution.defaultAppInstalled) {
            "所选默认应用未安装或无法起播，已暂时使用其他可起播应用。"
        } else {
            null
        },
        candidateNotice = if (installed.size > playable.size) {
            "仅列出已安装且具备确定性起播编排的应用；其他应用仍可在语音任务中显式指定。"
        } else {
            null
        },
    )
}

private fun TvAppPlugin.toStateDto(): ActivePluginDto = ActivePluginDto(
    id = id,
    displayName = displayName,
    icon = icon,
    capabilities = capabilities.map { it.id },
)
