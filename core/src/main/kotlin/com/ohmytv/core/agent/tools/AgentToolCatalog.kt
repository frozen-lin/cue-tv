package com.ohmytv.core.agent.tools

import com.ohmytv.core.agent.tools.device.LaunchAppTool
import com.ohmytv.core.agent.tools.device.MediaStateTool
import com.ohmytv.core.agent.tools.device.ObserveTool
import com.ohmytv.core.agent.tools.device.PressKeyTool
import com.ohmytv.core.agent.tools.device.ScreenshotTool
import com.ohmytv.core.agent.tools.device.SetTextTool
import com.ohmytv.core.agent.tools.device.SwipeTool
import com.ohmytv.core.agent.tools.device.TapTool
import com.ohmytv.core.agent.tools.device.WaitTool
import com.ohmytv.core.agent.tools.playback.PlayTool
import com.ohmytv.core.agent.tools.playback.PlaybackActionTool
import com.ohmytv.core.agent.tools.playback.PlaybackStartOperation
import com.ohmytv.core.agent.tools.playback.SearchTool
import com.ohmytv.core.agent.tools.playback.SwitchSourceTool
import com.ohmytv.core.agent.tools.task.AppGuideTool
import com.ohmytv.core.agent.tools.task.AskUserTool
import com.ohmytv.core.agent.tools.task.FailTool
import com.ohmytv.core.agent.tools.task.FinishTool
import com.ohmytv.core.llm.LlmTool

/**
 * 全部工具的唯一定义点。
 *
 * 通用工具（device/task）对所有插件可用；插件专属工具由激活插件贡献，
 * 未激活插件的工具不出现在 Schema 与执行注册表中。
 * 提示词 Schema、运行时实例和分发注册表都从同一份定义生成。
 */
object AgentToolCatalog {

    /** 通用工具：观测、电视动作、任务管理；不依赖任何应用插件。 */
    private val commonDefinitions: List<AgentToolDefinition> = listOf(
        AgentToolDefinition(ObserveTool.SPEC) { ObserveTool(it.device, it.vision) },
        AgentToolDefinition(TapTool.SPEC) { TapTool(it.device) },
        AgentToolDefinition(SetTextTool.SPEC) { SetTextTool(it.device) },
        AgentToolDefinition(PressKeyTool.SPEC) { PressKeyTool(it.device) },
        AgentToolDefinition(SwipeTool.SPEC) { SwipeTool(it.device) },
        AgentToolDefinition(LaunchAppTool.SPEC) {
            LaunchAppTool(it.device, it.targetPackageName, it.allowedLaunchPackages)
        },
        AgentToolDefinition(WaitTool.SPEC) { WaitTool(it.device) },
        AgentToolDefinition(ScreenshotTool.SPEC) { ScreenshotTool(it.device, it.vision) },
        AgentToolDefinition(MediaStateTool.SPEC) { MediaStateTool(it.device) },
        AgentToolDefinition(AskUserTool.SPEC) { AskUserTool(it.questionGate) },
        AgentToolDefinition(AppGuideTool.SPEC) { AppGuideTool(it.activePlugin) },
        AgentToolDefinition(FinishTool.SPEC) { FinishTool { it.lastPlayback } },
        AgentToolDefinition(FailTool.SPEC) { FailTool() },
    )

    /** 影视仓专属工具；TvBoxPlugin 迁移完成后改由插件贡献，此处删除。 */
    private val playbackDefinitions: List<AgentToolDefinition> = listOf(
        AgentToolDefinition(SearchTool.SPEC) { SearchTool(it.search) },
        AgentToolDefinition(PlayTool.SPEC) { PlayTool(PlaybackStartOperation(it)) },
        AgentToolDefinition(PlaybackActionTool.SPEC) { PlaybackActionTool(it.device) },
        AgentToolDefinition(SwitchSourceTool.SPEC) { SwitchSourceTool(PlaybackStartOperation(it)) },
    )

    /** 通用工具的规格；无论是否有激活插件都暴露给 LLM。 */
    val commonSpecs: List<LlmTool> = commonDefinitions.map { it.spec }

    /**
     * 激活插件对应的完整工具规格。
     *
     * [context] 中的 activePlugin 为 null 时只含通用工具；
     * 当前无插件时保留影视仓工具（向后兼容，TvBoxPlugin 迁移后移除该回退）。
     */
    fun specsFor(context: AgentToolContext): List<LlmTool> =
        definitionsFor(context).map { it.spec }

    /** 生成运行时定义列表；实例化与 Schema 共用，避免漂移。 */
    private fun definitionsFor(context: AgentToolContext): List<AgentToolDefinition> {
        val plugin = context.activePlugin
        val pluginDefs = plugin?.toolDefinitions()?.map { it(context) }.orEmpty()
        val fallback = if (plugin == null) playbackDefinitions else emptyList()
        return commonDefinitions + pluginDefs + fallback
    }

    /** 兼容旧调用：默认包含全部内置工具（通用 + 影视仓）。 */
    val specs: List<LlmTool> = (commonDefinitions + playbackDefinitions).map { it.spec }

    val names: Set<String> = specs.map { it.name }.toSet()

    fun instantiate(context: AgentToolContext): List<AgentTool> =
        definitionsFor(context).map { it.factory(context) }
}
