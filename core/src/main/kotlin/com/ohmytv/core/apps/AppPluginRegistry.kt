package com.ohmytv.core.apps

import com.ohmytv.core.settings.AppPackageProvider

/** 激活的插件：插件定义 + 实际安装的包信息。 */
data class ActiveAppPlugin(
    val plugin: TvAppPlugin,
    val packageName: String,
    val versionName: String?,
)

/**
 * 插件注册表，也是目标应用身份检测的唯一入口。
 *
 * 包名候选与搜索端口等身份知识由插件自持；这里只按已安装包名检测激活插件。
 * 当前为静态列举（插件随 APK 编译）；未来热加载只需替换 [plugins] 的来源，
 * 检测与激活逻辑不变。按注册顺序检测，命中第一个已安装插件；未命中时返回 null，
 * 宿主显式降级为无目标应用的纯通用 Agent。
 */
class AppPluginRegistry(
    val plugins: List<TvAppPlugin>,
) {
    /** 检测已安装应用并激活对应插件；无任何插件应用时返回 null（退化为纯通用 Agent）。 */
    fun detectActive(provider: AppPackageProvider): ActiveAppPlugin? {
        for (plugin in plugins) {
            for (candidate in plugin.packageCandidates) {
                val installed = runCatching { provider.installedApp(candidate) }.getOrNull()
                if (installed != null) {
                    return ActiveAppPlugin(plugin, installed.packageName, installed.versionName)
                }
            }
        }
        return null
    }
}
