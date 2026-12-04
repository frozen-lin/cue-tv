package com.ohmytv.core.apps.ktcp

import com.ohmytv.core.agent.DangerousActionCategory
import com.ohmytv.core.agent.DangerousActionSemantics
import com.ohmytv.core.agent.tools.AgentToolContext
import com.ohmytv.core.agent.tools.AgentToolDefinition
import com.ohmytv.core.apps.PluginCapability
import com.ohmytv.core.apps.TvAppPlugin
import com.ohmytv.core.apps.ktcp.tools.KtcpSearchTool

/**
 * 云视听极光（极光 TV）插件。
 *
 * 界面全自绘：观测不到任何节点，也没有远程搜索接口，搜索只能靠遥控按键
 * 在 6×6 自绘键盘上逐字母输入。贡献真机走查得到的按键路径与键盘网格，
 * 避免模型在读不到界面的情况下乱按或误以为 set_text 可用。
 */
class KtcpPlugin : TvAppPlugin {

    override val id: String = "ktcp"

    override val displayName: String = "云视听极光"

    override val aliases: List<String> = listOf("极光", "极光TV")

    override val packageCandidates: List<String> = PACKAGE_CANDIDATES

    override val icon: String = ICON

    override val capabilities: List<PluginCapability> = listOf(
        PluginCapability.SEARCH,
        PluginCapability.LAUNCH_APP,
    )

    override val guide: String = """
        云视听极光操作要点：
        - 界面全自绘，observe 读不到节点（dump 只有根节点），需要看画面时用 screenshot；
          点击只能靠坐标或纯按键，不要指望 tap 带 expectedText 校验。
        - 本应用不注册 MediaSession，media_state 恒为 UNKNOWN，不能用来判断是否起播；
          起播判断改看截图：广告页有倒计时文案，正片画面没有文字。
        - 搜索入口在左侧菜单。20.5.0 实测顺序：我的、搜索、历史、（SVIP 促销位）、首页、此刻、
          电视剧、电影、综艺、少儿、动漫、纪录片、游戏、SVIP；20.4.0 没有「此刻」，
          「历史」与「首页」之间那个只读得到 SVIP 的条目是促销位。
        - 进菜单：冷启动后焦点在右侧内容卡片，按 LEFT 进入左侧菜单，默认停在「首页」；
          再连续按 UP 三次依次经过促销位、历史，停在「搜索」，按 DPAD_CENTER 进入搜索页。
          每次按键后重新观察，连按过快会跳过目标项。
        - 搜索页没有输入框，set_text 与 input text 都无效，BACKSPACE 键也不生效；
          只能用 ktcp_search 工具或手动按方向键在自绘键盘上输入；
          进入搜索页后直接调用 ktcp_search（它从默认焦点 O 算路径），已经按过方向键就重进搜索页。
        - 键盘 6 列 × 6 行：A-F / G-L / M-R / S-X / Y Z 1 2 3 4 / 5 6 7 8 9 0；
          进入搜索页后默认焦点在第三行第三列的 O。键盘上方是功能行「清空」「退格」「T9 键盘」，
          从第三列按 UP 落到「退格」。
        - 输入拼音首字母即实时出结果（庆余年只需 q，qyn 也能出），不需要按搜索键；
          输入框提示「输入影片的首字母或全拼」。
        - 键盘最右列继续按 RIGHT 会跳出键盘落到「猜你想搜」，再按 RIGHT 进入结果卡片；
          联想词与结果都是自绘，读不到文字，要用 screenshot 判断再按 DPAD_CENTER。
        - 首个联想词可能是未上线季（例如「庆余年第三季」），详情页只有预约按钮；
          这类详情页还会叠加登录弹窗「按 0 键立即登录」，属于危险区域，不要按。
        - SVIP、开通SVIP、SVIP会员内容、立即领取、付费单片、白金包年都属于付费区域，
          一律交给确认门处理。
    """.trim()

    override val navigationHints: String = """
        - 界面全自绘，observe 读不到节点，看画面用 screenshot；media_state 恒为 UNKNOWN，不可作起播判据。
        - 搜索：冷启动后 LEFT 进菜单（停在首页），再 UP × 3 到「搜索」，DPAD_CENTER 进入。
        - 搜索页只能按键输入：6 列 × 6 行键盘，默认焦点在 O；
          用 ktcp_search 传拼音首字母，不要用 set_text。
        - 输入后联想词不可读：从键盘右列继续 RIGHT 落到「猜你想搜」，再 RIGHT 进结果卡片。
        - 详情页可能有登录弹窗（按 0 键立即登录）与 SVIP 付费项，不要按。
    """.trim()

    override fun toolDefinitions(): List<(AgentToolContext) -> AgentToolDefinition> = listOf(
        { AgentToolDefinition(KtcpSearchTool.SPEC) { KtcpSearchTool(it.device, TARGET_PACKAGE) } },
    )

    /**
     * 付费与登录语义；分类、签名与确认去重仍由通用层处理。
     *
     * 本应用没有可读节点，确认门主要靠工具名与参数命中；界面上的 SVIP 按钮无法被
     * 自动识别，因此 guide 里也写了同样的禁令，两层都要保留。
     */
    override val dangerousSemantics: List<DangerousActionSemantics> = listOf(
        DangerousActionSemantics(
            category = DangerousActionCategory.PAYMENT_MEMBERSHIP,
            toolNameKeywords = listOf("vip", "svip", "member", "purchase", "subscribe"),
            strongPhrases = listOf(
                "开通SVIP", "开通 SVIP", "SVIP会员内容", "SVIP 会员内容", "立即领取",
                "付费单片", "购买会员", "开通会员", "白金包年", "连续包月", "扫码购买",
            ),
            exactLabels = setOf("SVIP", "开通SVIP", "立即领取", "付费单片", "购买", "支付", "会员"),
            shortLabelKeywords = listOf("SVIP", "VIP", "开通", "领取", "付费", "购买", "支付", "会员"),
        ),
        DangerousActionSemantics(
            category = DangerousActionCategory.LOGIN_LOGOUT,
            toolNameKeywords = listOf("login", "logout", "signin", "signout"),
            strongPhrases = listOf("立即登录", "按0键立即登录", "按 0 键立即登录", "扫码登录", "退出登录"),
            exactLabels = setOf("登录", "退出登录", "立即登录"),
            shortLabelKeywords = listOf("登录", "注销"),
        ),
    )

    private companion object {
        const val TARGET_PACKAGE = "com.ktcp.video"
        /** 应用市场分发的变体包名，标签与入口 Activity 与主包一致。 */
        private const val MARKET_PACKAGE = "com.ktcp.svideo"
        val PACKAGE_CANDIDATES: List<String> = listOf(TARGET_PACKAGE, MARKET_PACKAGE)
        const val ICON: String = "tv"
    }
}
