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
 * 应用界面可观测但搜索框是自绘键盘，没有远程搜索端口；插件贡献真机走查得到的
 * 搜索/播放路径、危险区域语义与登录凭证字段，让通用 Agent 不必猜遥控器路径。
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

    override val historyNavigation: AppHistoryNavigation = AppHistoryNavigation(
        entryLabels = listOf("观看历史", "历史"),
        menuKeys = listOf(Key.DPAD_UP, Key.DPAD_UP),
    )

    override val guide: String = """
        银河奇异果操作要点：
        - 首页左侧菜单从上到下为会员中心、我的、搜索、观看历史、首页及分类。
          焦点初始在「首页」；去搜索要按 UP 两次到「搜索」，每次按键后先观测确认焦点，
          连按过快会跳到「会员中心」VIP 页。
        - 搜索页没有可写入输入框，set_text 与 input text 都无效；全键盘是三行字母，
          A B C D E F G H I / J K L M N O P Q R / S T U V W X Y Z，右侧是退格、清空与数字。
          只能 DPAD 移动焦点、DPAD_CENTER 逐字母输入拼音，联想词出现后移到联想词行确认搜索。
        - 搜索结果卡片标题可读，直接用 qigua_play 按标题点选；点击后先播贴片广告，
          广告结束才进入正片，播放中 UI 树只剩播放器节点，看 media_state 判断是否起播。
        - 正片中按 DOWN 打开播放面板，可看到简介、下一集、画质、倍速、选集等；
          面板首项是「开通VIP」，不要误按。
        - 会员中心、登录入口、VIP 开通页与「按键开通白金VIP跳过此广告」都属于危险区域，
          一律交给确认门处理。
    """.trim()

    override val navigationHints: String = """
        - 去搜索：从「首页」按 UP 两次到「搜索」，逐步确认焦点，别跳进会员中心。
        - 搜索页自绘键盘：DPAD 移动 + DPAD_CENTER 逐字母输入拼音，set_text 无效。
        - 结果卡片按标题点选；贴片广告结束后才进入正片，判断起播看 media_state。
        - 播放中按 DOWN 选集；面板首项是开通 VIP，不要误按。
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
            ),
            exactLabels = setOf("购买", "支付", "付费", "充值", "会员", "VIP", "开通VIP"),
            shortLabelKeywords = listOf("支付", "购买", "付费", "充值", "会员", "VIP"),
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
