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
import com.ohmytv.core.agent.tools.task.AskUserTool
import com.ohmytv.core.agent.tools.task.FailTool
import com.ohmytv.core.agent.tools.task.FinishTool
import com.ohmytv.core.llm.LlmTool

/**
 * 全部工具的唯一定义点。
 *
 * 新增工具只需实现 [AgentTool] 并在此追加一行：提示词 Schema、运行时实例
 * 和分发注册表都会自动同步。
 */
internal object AgentToolCatalog {

    private val definitions: List<AgentToolDefinition> = listOf(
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
        AgentToolDefinition(FinishTool.SPEC) { FinishTool { it.lastPlayback } },
        AgentToolDefinition(FailTool.SPEC) { FailTool() },
        AgentToolDefinition(SearchTool.SPEC) { SearchTool(it.search) },
        AgentToolDefinition(PlayTool.SPEC) { PlayTool(PlaybackStartOperation(it)) },
        AgentToolDefinition(PlaybackActionTool.SPEC) { PlaybackActionTool(it.device) },
        AgentToolDefinition(SwitchSourceTool.SPEC) { SwitchSourceTool(PlaybackStartOperation(it)) },
    )

    /** 暴露给 LLM 的工具规格，顺序与定义顺序一致。 */
    val specs: List<LlmTool> = definitions.map { it.spec }

    val names: Set<String> = specs.map { it.name }.toSet()

    fun instantiate(context: AgentToolContext): List<AgentTool> =
        definitions.map { it.factory(context) }
}
