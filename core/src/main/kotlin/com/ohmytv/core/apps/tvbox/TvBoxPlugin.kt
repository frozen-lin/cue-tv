package com.ohmytv.core.apps.tvbox

import com.ohmytv.core.agent.tools.AgentToolContext
import com.ohmytv.core.agent.tools.AgentToolDefinition
import com.ohmytv.core.apps.TvAppPlugin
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

    override val guide: String = """
        影视仓操作要点：
        - 搜索优先调用 search 工具（远程接口），失败会自动回退界面搜索。
        - 起播使用 play 工具，cardNodeId 只在刚观测到搜索结果时有效，
          提示过期后改用 keyword 重新搜索。
        - 换源跳过 VIP、会员、登录、购买来源；黑屏会自动换源。
        - 追加指令（下一集、换源、暂停）优先复用上一轮片名，
          直接调用 play、switch_source 或 playback_action。
    """.trim()

    override fun toolDefinitions(): List<(AgentToolContext) -> AgentToolDefinition> = listOf(
        { AgentToolDefinition(SearchTool.SPEC) { SearchTool(it.search) } },
        { AgentToolDefinition(PlayTool.SPEC) { PlayTool(PlaybackStartOperation(it)) } },
        { AgentToolDefinition(PlaybackActionTool.SPEC) { PlaybackActionTool(it.device) } },
        { AgentToolDefinition(SwitchSourceTool.SPEC) { SwitchSourceTool(PlaybackStartOperation(it)) } },
    )

    companion object {
        /** 包名候选，按优先级排列；身份知识由插件自持，通用层不再重复。 */
        val PACKAGE_CANDIDATES: List<String> = listOf(
            "com.huawei.himovceie",
            "com.github.tvbox.osc",
            "com.fongmi.android.tv",
        )

        /** 影视仓远程搜索服务端口。 */
        const val SEARCH_PORT: Int = 9978
    }
}
