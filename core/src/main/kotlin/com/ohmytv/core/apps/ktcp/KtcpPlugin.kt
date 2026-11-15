package com.ohmytv.core.apps.ktcp

import com.ohmytv.core.apps.PluginCapability
import com.ohmytv.core.apps.TvAppPlugin

/**
 * 云视听极光（极光 TV）插件。
 *
 * 首页以大图预览为主，无障碍几乎读不到内容；贡献导航要点，
 * 让模型先退出预览再用按键进入搜索页。
 */
class KtcpPlugin : TvAppPlugin {

    override val id: String = "ktcp"

    override val displayName: String = "云视听极光"

    override val packageCandidates: List<String> = PACKAGE_CANDIDATES

    override val icon: String = ICON

    override val capabilities: List<PluginCapability> = listOf(PluginCapability.LAUNCH_APP)

    override val guide: String = """
        云视听极光操作要点：
        - 没有远程搜索接口，只能走界面：进入搜索页后用 set_text 输入关键词。
        - 首页以大图预览为主，无障碍节点很少且截图常见黑屏，先按 BACK 退出预览。
        - 搜索入口在顶部导航，用 DPAD 移动到搜索图标后确认。
        - 起播后不要用截图确认，改看 media_state 的播放状态。
    """.trim()

    override val navigationHints: String = """
        - 首页预览态几乎读不到节点，先按 BACK 退出预览再 observe。
        - 搜索入口在顶部导航，用 DPAD 移动到搜索图标后确认。
    """.trim()

    private companion object {
        val PACKAGE_CANDIDATES: List<String> = listOf("com.ktcp.video")
        const val ICON: String = "tv"
    }
}
