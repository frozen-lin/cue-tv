package com.ohmytv.core.apps.mgtv

import com.ohmytv.core.agent.DangerousActionCategory
import com.ohmytv.core.agent.DangerousActionSemantics
import com.ohmytv.core.agent.tools.AgentToolContext
import com.ohmytv.core.agent.tools.AgentToolDefinition
import com.ohmytv.core.apps.PluginCapability
import com.ohmytv.core.apps.TvAppPlugin
import com.ohmytv.core.apps.history.AppHistoryNavigation
import com.ohmytv.core.apps.history.AppHistoryTool
import com.ohmytv.core.apps.mgtv.tools.MgtvControlTool
import com.ohmytv.core.apps.mgtv.tools.MgtvPlayTool
import com.ohmytv.core.apps.mgtv.tools.MgtvSearchTool
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.SensitiveFieldPatterns

/**
 * 芒果TV 插件。
 *
 * 首页与搜索页可观测，结果卡片标题可读且坐标点击有效；搜索框是自绘 6 列键盘，
 * 没有远程搜索端口。插件贡献真机走查得到的搜索与起播路径、会员/登录危险语义。
 */
class MgtvPlugin : TvAppPlugin {
    override val id: String = "mgtv"
    override val displayName: String = "芒果TV"
    override val packageCandidates: List<String> = PACKAGE_CANDIDATES
    override val icon: String = ICON

    override val capabilities: List<PluginCapability> = listOf(
        PluginCapability.SEARCH,
        PluginCapability.PLAYBACK,
        PluginCapability.LAUNCH_APP,
        PluginCapability.HISTORY,
    )

    override val historyNavigation: AppHistoryNavigation = AppHistoryNavigation(
        entryLabels = listOf("历史", "观看历史", "我的历史"),
        menuKeys = listOf(Key.DPAD_UP, Key.DPAD_UP),
    )

    override val guide: String = """
        芒果TV操作要点：
        - 启动后可能先出现微信扫码登录引导或 VIP 活动弹窗，默认焦点常落在登录/立即参与上；
          按 BACK 退出，不要确认。关闭「知道了」后，首页左侧焦点在「首页」。
        - 左菜单从上到下为登录、搜索、历史、VIP、首页、电视剧、综艺、电影、少儿、动漫、短剧、播客。
          去搜索要按 UP 三次，途中会经过 VIP 项，每次按键后先观测确认焦点。
        - 搜索页提示「输入影片或演员的首字母或全拼」。6 列键盘按 A B C D E F / G H I J K L /
          M N O P Q R / S T U V W X / Y Z 1 2 3 4 / 5 6 7 8 9 0 排列；
          字母键可点击或用 DPAD_CENTER 确认，input text 与 set_text 都无效。
        - 每输入一个字母，中间联想词与右侧结果会立即刷新，没有独立搜索按钮。
          结果动画期间 UI dump 可能失败，必要时用 screenshot 看画面。
        - 结果卡片标题在 content-desc 上，带 VIP/免费角标。首次点击卡片只聚焦，
          再次点击或确认才打开详情。免费内容有贴片广告，广告结束才进入正片；
          播放中 UI 树只剩焦点占位，media_state 也不可靠，判断起播以截图为主。
        - VIP 内容会弹「当前清晰度需登录后播放」；登录、开通会员、首月特惠与广告扫码都交给确认门处理。
    """.trim()

    override val navigationHints: String = """
        - 去搜索：首页焦点在「首页」，按 UP 三次到「搜索」，途中经过 VIP，逐步确认焦点。
        - 搜索页 6 列字母键盘，点击字母键或 DPAD_CENTER 输入拼音，input text 无效。
        - 结果卡片首次点击聚焦，再次确认打开详情；免费内容需等贴片广告结束。
        - 播放中 UI 不可读，判断起播看截图；VIP 内容会要求登录。
    """.trim()

    override fun toolDefinitions(): List<(AgentToolContext) -> AgentToolDefinition> = listOf(
        { AgentToolDefinition(MgtvSearchTool.SPEC) { MgtvSearchTool(it.device, TARGET_PACKAGE) } },
        {
            AgentToolDefinition(MgtvPlayTool.SPEC, MgtvPlayTool.CAPABILITY) {
                MgtvPlayTool(it.device)
            }
        },
        { AgentToolDefinition(MgtvControlTool.SPEC) { MgtvControlTool(it.device) } },
        AppHistoryTool.definition(
            name = "mgtv_history",
            appName = displayName,
            packageName = TARGET_PACKAGE,
            navigation = historyNavigation,
        ),
    )

    /** 会员购买与登录语义；分类和确认去重仍由通用层处理。 */
    override val dangerousSemantics: List<DangerousActionSemantics> = listOf(
        DangerousActionSemantics(
            category = DangerousActionCategory.PAYMENT_MEMBERSHIP,
            toolNameKeywords = listOf("vip", "member", "purchase", "subscribe", "checkout"),
            strongPhrases = listOf(
                "开通会员", "新用户首月15元特惠", "半年卡138元", "连续包月首月",
                "连续包年首年", "立即参与", "续费", "订阅", "付费观看",
            ),
            exactLabels = setOf("开通会员", "购买", "支付", "付费", "充值", "会员"),
            shortLabelKeywords = listOf("支付", "购买", "付费", "充值", "会员"),
        ),
        DangerousActionSemantics(
            category = DangerousActionCategory.LOGIN_LOGOUT,
            toolNameKeywords = listOf("login", "logout", "signin", "signout"),
            strongPhrases = listOf(
                "当前清晰度需登录后播放", "请使用微信扫码登录", "其他登录方式",
                "立即登录", "扫码登录", "退出登录",
            ),
            exactLabels = setOf("登录", "退出登录"),
            shortLabelKeywords = listOf("登录", "注销"),
        ),
    )

    /** 登录凭证字段；字段名来自客户端惯例，见 .scratch/mgtv/walkthrough.md。 */
    override val sensitiveFields: SensitiveFieldPatterns = SensitiveFieldPatterns(
        bareFieldPatterns = listOf(
            Regex("(?i)(mgtv|hunantv)_?token\\s*[=:：]?\\s*\\S+"),
            Regex("(?i)(iflow|pm2_token)\\s*[=:：]?\\s*\\S+"),
            Regex("(?i)access[_-]?token\\s*[=:：]?\\s*\\S+"),
            Regex("(?i)(cookie|set-cookie)\\s*[=:：]?\\s*\\S+"),
        ),
    )

    private companion object {
        const val TARGET_PACKAGE = "com.hunantv.license"
        val PACKAGE_CANDIDATES: List<String> = listOf(TARGET_PACKAGE)
        const val ICON = "tv"
    }
}
