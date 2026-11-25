package com.ohmytv.server.routes

import com.ohmytv.core.apps.PluginCapability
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
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.serialization.Serializable

/** 用户可见操作入口；与 Agent 的 capabilities 解耦，字符串值是网页契约的一部分。 */
internal object ExposedFeatures {
    const val SEARCH = "search"
    const val PLAY = "play"
    const val LAUNCH = "launch"
    const val HISTORY = "history"
}

/** 插件公开摘要；只包含网页展示所需字段，不包含包名、端口等身份知识。 */
@Serializable
internal data class ActivePluginDto(
    val id: String,
    val displayName: String,
    val icon: String? = null,
    val capabilities: List<String> = emptyList(),
    /** 后端判定可向用户暴露的操作，网页只按这里渲染，不再解读 capabilities。 */
    val exposedFeatures: List<String> = emptyList(),
    val installed: Boolean = true,
    val playable: Boolean = false,
)

/** 插件状态响应；active 指向当前实际使用的目标应用。 */
@Serializable
internal data class PluginStateDto(
    val active: Boolean,
    val plugin: ActivePluginDto? = null,
    val installedPlugins: List<ActivePluginDto> = emptyList(),
    /** 全部已注册插件，含未安装；网页图标列表的唯一数据源。 */
    val allPlugins: List<ActivePluginDto> = emptyList(),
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

/** 按插件 id 启动请求；包名由服务端从已安装插件解析，网页不接触包名。 */
@Serializable
internal data class LaunchPluginRequest(
    val pluginId: String = "",
)

@Serializable
internal data class LaunchPluginResultDto(
    val success: Boolean,
    val message: String = "",
)

/**
 * 插件状态与默认应用接口。
 *
 * 网页按已安装插件渲染默认应用下拉，按全量插件渲染控制页图标列表；
 * 读写接口与配置、模型接口共用局域网、同源、会话和限流校验。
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

    post("/api/plugin/launch") {
        if (!call.authorizeProtectedRequest(controller, config)) {
            return@post
        }
        val request = runCatching {
            routeJson.decodeFromString<LaunchPluginRequest>(call.receiveText())
        }.getOrNull()
        if (request == null) {
            call.respondApiError(HttpStatusCode.BadRequest, "启动应用请求格式不正确")
            return@post
        }
        val installed = controller.installedAppPlugins()
            .firstOrNull { it.plugin.id == request.pluginId.trim() }
        if (installed == null) {
            call.respondApiError(HttpStatusCode.BadRequest, "所选应用未安装，无法启动")
            return@post
        }
        if (!config.isLaunchAllowed(installed.packageName)) {
            call.respondApiError(HttpStatusCode.Forbidden, "不允许启动该应用")
            return@post
        }
        val gateway = controller.deviceGateway
        if (gateway == null) {
            call.respondJson(
                HttpStatusCode.OK,
                LaunchPluginResultDto(success = false, message = "设备控制通道不可用"),
            )
            return@post
        }
        val result = runCatching { gateway.launchApp(installed.packageName) }.getOrNull()
        call.respondJson(
            HttpStatusCode.OK,
            LaunchPluginResultDto(
                success = result?.success == true,
                message = result?.error ?: result?.reason ?: "",
            ),
        )
    }
}

/** 只从控制器装配状态构造 DTO；解析与存储都不在路由层重复实现。 */
internal fun TvAgentController.pluginState(): PluginStateDto {
    val resolution = defaultAppResolution()
    val installed = installedAppPlugins()
    val playable = playableInstalledPlugins()
    val installedIds = installed.map { it.plugin.id }.toSet()
    val playableIds = playable.map { it.plugin.id }.toSet()
    val target = resolution.targetPlugin
    return PluginStateDto(
        active = target != null,
        plugin = target?.let { active ->
            active.plugin.toStateDto(
                installed = active.plugin.id in installedIds,
                playable = active.plugin.id in playableIds,
            )
        },
        installedPlugins = playable.map {
            it.plugin.toStateDto(installed = true, playable = true)
        },
        allPlugins = allAppPlugins().map { plugin ->
            plugin.toStateDto(
                installed = plugin.id in installedIds,
                playable = plugin.id in playableIds,
            )
        },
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

/** 后端独立完成「是否向用户暴露」的决策，网页不读 capabilities。 */
private fun TvAppPlugin.exposedFeatures(installed: Boolean, playable: Boolean): List<String> {
    if (!installed) {
        return emptyList()
    }
    return buildList {
        if (PluginCapability.SEARCH in capabilities) {
            add(ExposedFeatures.SEARCH)
        }
        if (PluginCapability.PLAYBACK in capabilities && playable) {
            add(ExposedFeatures.PLAY)
        }
        if (PluginCapability.LAUNCH_APP in capabilities) {
            add(ExposedFeatures.LAUNCH)
        }
        if (PluginCapability.HISTORY in capabilities) {
            add(ExposedFeatures.HISTORY)
        }
    }
}

private fun TvAppPlugin.toStateDto(installed: Boolean, playable: Boolean) = ActivePluginDto(
    id = id,
    displayName = displayName,
    icon = icon,
    capabilities = capabilities.map { it.id },
    exposedFeatures = exposedFeatures(installed, playable),
    installed = installed,
    playable = playable,
)
