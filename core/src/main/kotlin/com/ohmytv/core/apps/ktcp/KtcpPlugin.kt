package com.ohmytv.core.apps.ktcp

import com.ohmytv.core.apps.PluginCapability
import com.ohmytv.core.apps.TvAppPlugin

/**
 * 云视听极光（极光 TV）插件。
 *
 * 界面全自绘：观测不到任何节点，也没有远程搜索接口，搜索只能靠遥控按键
 * 在自绘键盘上逐字母输入。贡献真机走查得到的按键路径，避免模型在
 * 读不到界面的情况下乱按或误以为 set_text 可用。
 */
class KtcpPlugin : TvAppPlugin {

    override val id: String = "ktcp"

    override val displayName: String = "云视听极光"

    override val packageCandidates: List<String> = PACKAGE_CANDIDATES

    override val icon: String = ICON

    override val capabilities: List<PluginCapability> = listOf(PluginCapability.LAUNCH_APP)

    override val guide: String = """
        云视听极光操作要点：
        - 界面全自绘，observe 读不到节点，需要看画面时用 screenshot；
          播放画面可能截不到，判断是否起播改看 media_state。
        - 搜索入口在左侧菜单的「搜索」项。菜单自上而下为：
          我的、搜索、历史、随便看看、首页、电视剧、电影、综艺、少儿、动漫、纪录片、游戏、SVIP、付费单片。
          从首页按 LEFT 把焦点移进左菜单（默认停在「首页」），再连续按 UP，
          直到焦点停在「搜索」，此时右侧变成搜索页，按 DPAD_CENTER 进入。
        - 搜索页没有软键盘和可写入的输入框，set_text 无效，只能逐字母按键。
          进入后字母键盘已显示，按 DPAD 把焦点移到键盘上再用 DPAD_CENTER 选字母。
          键盘固定 6 列：A B C D E F / G H I J K L / M N O P Q R / S T U V W X /
          Y Z 1 2 3 4 / 5 6 7 8 9 0；顶部有清空、退格、T9 键盘切换。
          输入框提示「输入影片的首字母或全拼」。
        - 输入拼音首字母即实时出结果（庆余年输 q y n），不需要再按搜索键；
          同时出现「猜你想搜」和「全部xx的结果」。
        - 键盘行末继续 RIGHT 会跳出键盘落到「猜你想搜」，再 RIGHT 一次进入结果卡片网格，
          DPAD_CENTER 打开详情。
    """.trim()

    override val navigationHints: String = """
        - 界面全自绘，observe 读不到节点，看画面用 screenshot。
        - 搜索在左侧菜单「搜索」项：先按 LEFT 进菜单，再连续 UP 到「搜索」，DPAD_CENTER 进入。
        - 搜索页只能按键输入：6 列字母键盘，DPAD 移动焦点 + DPAD_CENTER 选字母，
          set_text 无效；输入拼音首字母即出结果。
    """.trim()

    private companion object {
        val PACKAGE_CANDIDATES: List<String> = listOf("com.ktcp.video")
        const val ICON: String = "tv"
    }
}
