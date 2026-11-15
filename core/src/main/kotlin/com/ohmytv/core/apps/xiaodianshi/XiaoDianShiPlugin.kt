package com.ohmytv.core.apps.xiaodianshi

import com.ohmytv.core.apps.PluginCapability
import com.ohmytv.core.apps.TvAppPlugin

/**
 * 云视听小电视（哔哩哔哩 TV 版）插件。
 *
 * 该应用没有可供通用层调用的搜索/起播接口，界面又是自绘的：
 * 贡献操作知识与按键导航要点，让模型用通用按键和点击完成操作。
 */
class XiaoDianShiPlugin : TvAppPlugin {

    override val id: String = "xiaodianshi"

    override val displayName: String = "云视听小电视"

    override val packageCandidates: List<String> = PACKAGE_CANDIDATES

    override val icon: String = ICON

    override val capabilities: List<PluginCapability> = listOf(PluginCapability.LAUNCH_APP)

    override val guide: String = """
        云视听小电视操作要点：
        - 没有远程搜索接口，只能走界面：先进入搜索页，再用 set_text 输入关键词。
        - 首页会自动播放预览视频，此时无障碍节点很少，先按 BACK 退出预览再观察。
        - 顶部导航包含动画、TV专享、漫剧、频道、番剧、国创、电影、纪录片、电视剧。
        - 搜索入口是自绘图标，没有文本和 resource-id，需要方向键移动或按坐标点击。
        - 起播后不要用截图确认，改看 media_state 的播放状态。
    """.trim()

    override val navigationHints: String = """
        - 首页预览态节点很少，操作前先按 BACK 退出预览，再 observe。
        - 搜索入口是自绘图标，无文本；用 DPAD 在顶部导航移动或用坐标点击。
    """.trim()

    private companion object {
        val PACKAGE_CANDIDATES: List<String> = listOf("com.xiaodianshi.tv.yst")
        const val ICON: String = "tv"
    }
}
