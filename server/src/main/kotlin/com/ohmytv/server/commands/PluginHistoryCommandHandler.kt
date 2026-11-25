package com.ohmytv.server.commands

import com.ohmytv.core.apps.history.AppHistoryOpener
import com.ohmytv.core.device.Observation
import com.ohmytv.server.TvAgentConfig
import com.ohmytv.server.TvAgentController

internal data class PluginHistoryResult(
    val success: Boolean,
    val message: String,
    val observation: Observation? = null,
)

/** 网页「历史记录」入口：按插件 id 解析已安装应用后复用插件历史导航。 */
internal class PluginHistoryCommandHandler(
    private val controller: TvAgentController,
    private val config: TvAgentConfig,
) {
    suspend fun open(pluginId: String): PluginHistoryResult {
        val id = pluginId.trim()
        if (id.isEmpty() || id.length > MAX_PLUGIN_ID_LENGTH) {
            return PluginHistoryResult(false, "插件标识不合法")
        }
        val installed = controller.installedAppPlugins().firstOrNull { it.plugin.id == id }
            ?: return PluginHistoryResult(false, "所选应用未安装，无法打开历史记录")
        val navigation = installed.plugin.historyNavigation
            ?: return PluginHistoryResult(false, "${installed.plugin.displayName}不支持历史记录")
        val device = controller.deviceGateway
            ?: return PluginHistoryResult(false, "设备控制通道不可用")
        val initial = device.observe()
        if (initial.packageName != installed.packageName &&
            !config.isLaunchAllowed(installed.packageName)
        ) {
            return PluginHistoryResult(false, "不允许启动该应用", initial)
        }
        val result = AppHistoryOpener(device).open(
            initial = initial,
            packageName = installed.packageName,
            appName = installed.plugin.displayName,
            navigation = navigation,
        )
        return PluginHistoryResult(result.success, result.message, result.observation)
    }

    private companion object {
        const val MAX_PLUGIN_ID_LENGTH = 64
    }
}
