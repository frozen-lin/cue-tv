package com.ohmytv.core.agent

import com.ohmytv.core.apps.TvAppPlugin

/**
 * 当前前台应用的导航要点。
 *
 * 通用层只负责挑选与注入：具体包名、按键路径和界面事实由插件通过
 * [TvAppPlugin.navigationHints] 提供，这里不硬编码任何应用。
 */
object AppNavigationGuides {

    /** 按前台包名匹配插件并返回其导航要点；没有匹配插件时返回 null。 */
    fun forPackage(packageName: String?, plugins: List<TvAppPlugin>): String? {
        if (packageName == null) {
            return null
        }
        return plugins
            .firstOrNull { packageName in it.packageCandidates }
            ?.navigationHints
            ?.takeIf { it.isNotBlank() }
    }
}
