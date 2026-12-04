package com.ohmytv.core.apps.qigua

import com.ohmytv.core.agent.DangerousActionCategory
import com.ohmytv.core.agent.DangerousActionSemantics
import com.ohmytv.core.agent.tools.AgentToolContext
import com.ohmytv.core.agent.tools.AgentToolDefinition
import com.ohmytv.core.apps.PluginCapability
import com.ohmytv.core.apps.TvAppPlugin
import com.ohmytv.core.apps.history.AppHistoryNavigation
import com.ohmytv.core.apps.history.AppHistoryTool
import com.ohmytv.core.apps.qigua.tools.QiguaControlTool
import com.ohmytv.core.apps.qigua.tools.QiguaPlayTool
import com.ohmytv.core.apps.qigua.tools.QiguaSearchTool
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.SensitiveFieldPatterns

/**
 * 银河奇异果（爱奇艺 TV 版）插件。
 *
 * 界面节点可读，但搜索框是自绘键盘、`input text` 无效；字母键本身是可点击节点，
 * 插件据此提供确定性输入工具，并贡献真机走查得到的路径、危险区域语义与登录凭证字段。
 */
class QiguaPlugin : TvAppPlugin {
    override val id: String = "qigua"
    override val displayName: String = "银河奇异果"
    override val aliases: List<String> = listOf("爱奇艺")
    override val packageCandidates: List<String> = PACKAGE_CANDIDATES
    override val icon: String = ICON

    /** 提供搜索与起播工具，目标包名使通用 launch_app 可启动本应用。 */
    override val capabilities: List<PluginCapability> = listOf(
        PluginCapability.SEARCH,
        PluginCapability.PLAYBACK,
        PluginCapability.LAUNCH_APP,
        PluginCapability.HISTORY,
    )

    /** 「观看历史」在「首页」上方一格，按一次 UP 即可命中。 */
    override val historyNavigation: AppHistoryNavigation = AppHistoryNavigation(
        entryLabels = listOf("观看历史", "历史"),
        menuKeys = listOf(Key.DPAD_UP),
    )

    override val guide: String = """
        银河奇异果操作要点：
        - 冷启动会先弹营销浮层，此时 observe 只剩一个「按【返回键】关闭」节点；
          先按 BACK 关掉浮层，界面才可读。
        - 左侧菜单从上到下为会员中心、我的、搜索、观看历史、首页、免费短视频、免费影视、
          电视剧、短剧、电影、云影院、综艺、少儿、动漫。焦点初始在「首页」；
          去搜索按 UP 两次到「搜索」，去观看历史按 UP 一次；每次按键后先观测确认焦点，
          连按过快会跳到「会员中心」VIP 页。
        - 搜索页没有可写入输入框，set_text 与 input text 都无效；但字母键是可点击节点，
          优先用 qigua_search 传 initials（如庆余年传 qyn）逐字母点击，
          也可以 DPAD 在全键盘上逐字母输入后按 DPAD_CENTER。
        - 全键盘三行字母：a-i / j-r / s-z，右侧是退格、清空与数字 0-9；
          顶部还有「全键盘」「一字键盘」「语音搜索」三种切换。
          输入拼音首字母即出现联想词（resource-id search_left_guess_tv），可直接点选。
        - 联想词不一定有直接结果：点选后可能落到「没有找到这个内容，可以看看下面的相关推荐~」，
          此时改用相关推荐卡片，或换一个更精确的拼音。
        - 点结果卡片后先播贴片广告（本次走查约 102 秒），广告页只有倒计时与
          「按【下键】选集、看简介」提示，广告期间按 DOWN 不会打开面板；
          广告结束才进入正片。
        - 本应用不注册 MediaSession（dumpsys media_session 无记录），media_state 恒为 UNKNOWN，
          不能用来判断是否起播；播放中 UI 树只剩播放器节点，判断起播改看截图内容。
        - 正片中按 DOWN 打开播放面板，默认焦点在「开通VIP」；其余为简介、下一集、画质、
          音效、倍速、收藏、更多，下方是选集/课程列表。面板首项是付费入口，不要误按。
        - 会员中心、登录入口、VIP 开通页、「白金包年加赠31天」「按键开通白金VIP跳过此广告」
          都属于危险区域，一律交给确认门处理。
    """.trim()

    override val navigationHints: String = """
        - 启动先按 BACK 关掉营销浮层，否则 observe 只有一个「按【返回键】关闭」节点。
        - 去搜索：从「首页」按 UP 两次到「搜索」，逐步确认焦点，别跳进会员中心。
        - 搜索页 set_text 与 input text 无效；用 qigua_search 传拼音首字母逐字母点击键盘。
        - 结果卡片按标题点选；贴片广告约 102 秒，广告结束才进正片。
        - media_state 恒为 UNKNOWN，判断起播看截图；播放中 UI 树只剩播放器节点。
        - 播放中按 DOWN 出面板；面板首项是开通 VIP，不要误按。
    """.trim()

    override fun toolDefinitions(): List<(AgentToolContext) -> AgentToolDefinition> = listOf(
        { AgentToolDefinition(QiguaSearchTool.SPEC) { QiguaSearchTool(it.device, TARGET_PACKAGE) } },
        {
            AgentToolDefinition(QiguaPlayTool.SPEC, QiguaPlayTool.CAPABILITY) {
                QiguaPlayTool(it.device)
            }
        },
        { AgentToolDefinition(QiguaControlTool.SPEC) { QiguaControlTool(it.device) } },
        AppHistoryTool.definition(
            name = "qigua_history",
            appName = displayName,
            packageName = TARGET_PACKAGE,
            navigation = historyNavigation,
        ),
    )

    /** 会员、登录与支付语义；分类和确认去重仍由通用层处理。 */
    override val dangerousSemantics: List<DangerousActionSemantics> = listOf(
        DangerousActionSemantics(
            category = DangerousActionCategory.PAYMENT_MEMBERSHIP,
            toolNameKeywords = listOf("vip", "member", "purchase", "subscribe", "checkout"),
            strongPhrases = listOf(
                "购买VIP会员", "开通会员", "开通VIP", "立即开通", "扫码购买会员",
                "连续包年", "续费", "订阅", "付费观看", "白金VIP首年特惠",
                "白金包年加赠31天", "双12白金包年加赠31天", "按键开通白金VIP跳过此广告",
                "开通SVIP", "立即领取", "云影院付费",
            ),
            exactLabels = setOf("购买", "支付", "付费", "充值", "会员", "VIP", "开通VIP", "开通SVIP"),
            shortLabelKeywords = listOf("支付", "购买", "付费", "充值", "会员", "VIP", "SVIP", "开通"),
        ),
        DangerousActionSemantics(
            category = DangerousActionCategory.LOGIN_LOGOUT,
            toolNameKeywords = listOf("login", "logout", "signin", "signout"),
            strongPhrases = listOf("立即登录", "请先登录", "退出登录", "扫码登录"),
            exactLabels = setOf("登录", "退出登录"),
            shortLabelKeywords = listOf("登录", "注销"),
        ),
    )

    /** 登录凭证与订单字段；字段名来自爱奇艺客户端惯例，不写进通用脱敏器。 */
    override val sensitiveFields: SensitiveFieldPatterns = SensitiveFieldPatterns(
        bareFieldPatterns = listOf(
            Regex("(?i)(qiyi|qigua|vip)_?token\\s*[=:：]?\\s*\\S+"),
            Regex("(?i)access[_-]?token\\s*[=:：]?\\s*\\S+"),
            Regex("(?i)(cookie|set-cookie)\\s*[=:：]?\\s*\\S+"),
        ),
    )

    private companion object {
        const val TARGET_PACKAGE = "com.gitvdemo.video"
        val PACKAGE_CANDIDATES: List<String> = listOf(TARGET_PACKAGE)
        const val ICON = "tv"
    }
}
