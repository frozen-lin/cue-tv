package com.ohmytv.core.device

/**
 * 可启动应用的显示信息。
 *
 * 只保留用户在电视上能看到的名称与包名，避免把图标、路径等无关信息
 * 带进提示词。
 */
data class LaunchableApp(
    val displayName: String,
    val packageName: String,
)

/**
 * 已安装可启动应用清单。
 *
 * Agent 需要按用户口语化的应用名启动应用，而 core 不能依赖 Android，
 * 因此由平台层实现并在运行时装配处注入。
 */
fun interface InstalledAppsProvider {
    fun apps(): List<LaunchableApp>
}

/** 没有可用清单时的空实现；launch_app 退化为只接受包名。 */
val EmptyInstalledAppsProvider: InstalledAppsProvider = InstalledAppsProvider { emptyList() }
