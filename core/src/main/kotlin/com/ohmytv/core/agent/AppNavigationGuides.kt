package com.ohmytv.core.agent

/**
 * 内置应用导航要点。
 *
 * 部分电视应用的界面对无障碍不可读：首页自动播放预览、搜索入口是自绘图标，
 * 观测只能拿到少量节点。这里按包名提供已验证的按键路径，写进执行提示，
 * 让模型用 press_key 而不是 tap 节点来操作。
 *
 * 只记录真机验证过的事实；未验证的应用不要出现在这里。
 */
object AppNavigationGuides {

    private val GUIDES: Map<String, String> = mapOf(
        "com.xiaodianshi.tv.yst" to """
            - 首页会自动播放预览视频，此时无障碍只能读到少量节点，导航栏不可见。
            - 需要操作前先按 BACK 退出预览，等界面稳定后再 observe。
            - 顶部导航包含：动画、TV专享、漫剧、频道、番剧、国创、电影、纪录片、电视剧。
            - 搜索入口是自绘图标，没有文本或 resource-id，只能靠按键或坐标到达。
        """.trimIndent(),
        "com.ktcp.video" to """
            - 首页以大图预览为主，无障碍节点很少，且截图常见黑屏。
            - 先按 BACK 退出预览，再用方向键进入顶部导航查找搜索入口。
        """.trimIndent(),
    )

    /** 按前台包名取导航要点；没有记录时返回 null。 */
    fun forPackage(packageName: String?): String? = packageName?.let { GUIDES[it] }
}
