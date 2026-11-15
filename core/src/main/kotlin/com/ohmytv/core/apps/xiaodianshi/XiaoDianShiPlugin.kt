package com.ohmytv.core.apps.xiaodianshi

import com.ohmytv.core.apps.PluginCapability
import com.ohmytv.core.apps.TvAppPlugin

/**
 * 云视听小电视（哔哩哔哩 TV 版）插件。
 *
 * 首页是全屏预览播放，停留即自动播放；导航层与键盘都由应用自绘，
 * 观测读不到节点，也没有远程搜索接口。贡献真机走查得到的按键路径与
 * 搜索输入方式，避免模型在预览态反复停留或误判 set_text、坐标点击可用。
 */
class XiaoDianShiPlugin : TvAppPlugin {

    override val id: String = "xiaodianshi"

    override val displayName: String = "云视听小电视"

    override val packageCandidates: List<String> = PACKAGE_CANDIDATES

    override val icon: String = ICON

    override val capabilities: List<PluginCapability> = listOf(PluginCapability.LAUNCH_APP)

    override val guide: String = """
        云视听小电视操作要点：
        - 首页是全屏预览播放，停下来会自动播放；呼出导航层后必须连续快速按键，不要等待。
        - 界面自绘，observe 读不到节点，需要看画面时用 screenshot；
          播放画面可能截不到，判断是否起播改看 media_state。
        - 搜索入口在顶栏最左侧的搜索框。从预览态按 BACK 退出预览并呼出导航层，
          立刻按 UP 两次把焦点移到顶栏搜索框，按 DPAD_CENTER 进入搜索页。
        - 搜索页焦点一开始落在热搜词列表，要按 UP 若干次上移到顶部输入框，
          再按 DPAD_CENTER 弹出字母键盘；输入框到键盘之间还隔着「清空」「退格」一行。
        - 键盘固定 6 列，A B C D E F / G H I J K L / M N O P Q R / S T U V W X /
          Y Z 1 2 3 4 / 5 6 7 8 9 0；只能 DPAD 移动焦点、DPAD_CENTER 选字母，
          set_text、坐标点击和直接写文本都无效。输入框提示「输入关键字或关键字首字母」。
        - 输入拼音首字母或全拼后按 DPAD_CENTER 出结果，再从结果列表进入详情。
    """.trim()

    override val navigationHints: String = """
        - 首页预览会自动播放，操作要连续快速；按 BACK 退出预览呼出导航层后立即按键。
        - 搜索在顶栏最左搜索框：BACK 退出预览后 UP 两次 + DPAD_CENTER 进入。
        - 搜索页先 UP 到顶部输入框再确认弹出键盘；6 列字母键盘，DPAD 移动 + 确认选字母，
          set_text 无效。
    """.trim()

    private companion object {
        val PACKAGE_CANDIDATES: List<String> = listOf("com.xiaodianshi.tv.yst")
        const val ICON: String = "tv"
    }
}
