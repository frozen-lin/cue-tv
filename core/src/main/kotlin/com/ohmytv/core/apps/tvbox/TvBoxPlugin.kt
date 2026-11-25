package com.ohmytv.core.apps.tvbox

import com.ohmytv.core.agent.DangerousActionCategory
import com.ohmytv.core.agent.DangerousActionSemantics
import com.ohmytv.core.agent.tools.AgentToolContext
import com.ohmytv.core.agent.tools.AgentToolDefinition
import com.ohmytv.core.apps.PluginCapability
import com.ohmytv.core.apps.TvAppPlugin
import com.ohmytv.core.apps.history.AppHistoryNavigation
import com.ohmytv.core.apps.history.AppHistoryTool
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.SensitiveFieldPatterns
import com.ohmytv.core.playback.PlaybackDependencies
import com.ohmytv.core.playback.PlaybackOrchestratorPort
import com.ohmytv.core.apps.tvbox.playback.PlaybackOrchestrator
import com.ohmytv.core.apps.tvbox.tools.PlayTool
import com.ohmytv.core.apps.tvbox.tools.PlaybackActionTool
import com.ohmytv.core.apps.tvbox.tools.PlaybackStartOperation
import com.ohmytv.core.apps.tvbox.tools.SearchTool
import com.ohmytv.core.apps.tvbox.tools.SwitchSourceTool

/**
 * 影视仓（TVBox 魔改分支）插件。
 *
 * 贡献搜索与起播工具：远程搜索优先 9978 端口、UI 搜索兜底，
 * 确定性起播编排（选卡 -> 详情 -> 选集 -> 起播 -> 验证 -> 换源）。
 */
class TvBoxPlugin : TvAppPlugin {
    override val id: String = "tvbox"

    override val displayName: String = "影视仓"

    override val packageCandidates: List<String> = PACKAGE_CANDIDATES

    override val searchPort: Int? = SEARCH_PORT

    override val supportsDeterministicPlayback: Boolean = true

    override val icon: String = ICON

    /**
     * 影视仓能力声明：搜索、起播、换源；目标包名身份使通用 launch_app 可启动本应用。
     */
    override val capabilities: List<PluginCapability> = listOf(
        PluginCapability.SEARCH,
        PluginCapability.PLAYBACK,
        PluginCapability.SWITCH_SOURCE,
        PluginCapability.LAUNCH_APP,
        PluginCapability.HISTORY,
    )

    override val historyNavigation: AppHistoryNavigation = AppHistoryNavigation(
        entryLabels = listOf("历史", "观看历史", "我的历史", "播放历史"),
        menuKeys = listOf(Key.DPAD_LEFT) + List(6) { Key.DPAD_UP },
    )

    override val guide: String = """
        影视仓操作要点：
        - 搜索优先调用 search 工具（远程接口），失败会自动回退界面搜索。
        - 起播使用 play 工具，cardNodeId 只在刚观测到搜索结果时有效，
          提示过期后改用 keyword 重新搜索。
        - 换源跳过 VIP、会员、登录、购买来源；黑屏不自动换源，请手动切换来源。
        - 追加指令（下一集、换源、暂停）优先复用上一轮片名，
          直接调用 play、switch_source 或 playback_action。
    """.trim()

    override fun toolDefinitions(): List<(AgentToolContext) -> AgentToolDefinition> = listOf(
        { AgentToolDefinition(SearchTool.SPEC) { SearchTool(it.search) } },
        {
            AgentToolDefinition(PlayTool.SPEC, PlayTool.CAPABILITY) {
                PlayTool(PlaybackStartOperation(it))
            }
        },
        { AgentToolDefinition(PlaybackActionTool.SPEC) { PlaybackActionTool(it.device) } },
        {
            AgentToolDefinition(SwitchSourceTool.SPEC, SwitchSourceTool.CAPABILITY) {
                SwitchSourceTool(PlaybackStartOperation(it))
            }
        },
        AppHistoryTool.definition(
            name = "tvbox_history",
            appName = displayName,
            packageName = PACKAGE_CANDIDATES.first(),
            navigation = historyNavigation,
        ),
    )

    /**
     * 影视仓支付/会员领域危险语义。
     *
     * 通用层已保留支付类基线词表（无插件时仍可分类），这里再声明应用领域词表，
     * 让插件语义成为可扩展的单一来源。
     */
    override val dangerousSemantics: List<DangerousActionSemantics> = listOf(
        DangerousActionSemantics(
            category = DangerousActionCategory.PAYMENT_MEMBERSHIP,
            toolNameKeywords = listOf("vip", "member", "purchase", "subscribe", "checkout"),
            strongPhrases = listOf(
                "开通会员", "开通vip", "立即开通", "续费", "订阅", "付费观看",
                "购买后观看", "会员专享", "仅限会员", "vip专享", "扫码开通专属权益",
            ),
            exactLabels = setOf("购买", "支付", "付费", "充值", "会员", "vip", "开通"),
            shortLabelKeywords = listOf("支付", "购买", "付费", "充值", "会员", "vip"),
        ),
    )

    /**
     * 影视仓播放地址字段名；通用脱敏器不再写死该字段。
     */
    override val sensitiveFields: SensitiveFieldPatterns = SensitiveFieldPatterns(
        resourceIdPatterns = listOf(SENSITIVE_PLAY_URL_RESOURCE),
        bareFieldPatterns = listOf(SENSITIVE_PLAY_URL_FIELD),
    )

    override fun playbackOrchestratorPort(deps: PlaybackDependencies): PlaybackOrchestratorPort =
        PlaybackOrchestrator(
            device = deps.device,
            searchGateway = deps.searchGateway,
            clock = deps.clock,
            targetPackageName = deps.targetPackageName,
        )

    companion object {
        /** 受控图标标识；网页只按标识选内置图标，不接收原始 HTML。 */
        const val ICON: String = "tv"

        /** 包名候选，按优先级排列；身份知识由插件自持，通用层不再重复。 */
        val PACKAGE_CANDIDATES: List<String> = listOf(
            "com.huawei.himovceie",
            "com.github.tvbox.osc",
            "com.fongmi.android.tv",
        )

        /** 影视仓远程搜索服务端口。 */
        const val SEARCH_PORT: Int = 9978

        private val SENSITIVE_PLAY_URL_RESOURCE = Regex("(?i)tvPlayUrl")
        private val SENSITIVE_PLAY_URL_FIELD = Regex("(?i)tvPlayUrl\\s*[=:：]?\\s*\\S*")
    }
}
