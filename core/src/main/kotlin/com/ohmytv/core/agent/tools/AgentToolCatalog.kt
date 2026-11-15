package com.ohmytv.core.agent.tools

import com.ohmytv.core.agent.tools.device.LaunchAppTool
import com.ohmytv.core.agent.tools.device.MediaStateTool
import com.ohmytv.core.agent.tools.device.ObserveTool
import com.ohmytv.core.agent.tools.device.PressKeyTool
import com.ohmytv.core.agent.tools.device.ScreenshotTool
import com.ohmytv.core.agent.tools.device.SetTextTool
import com.ohmytv.core.agent.tools.device.SetVolumeTool
import com.ohmytv.core.agent.tools.device.SwipeTool
import com.ohmytv.core.agent.tools.device.TapTool
import com.ohmytv.core.agent.tools.device.WaitTool
import com.ohmytv.core.agent.tools.task.AppGuideTool
import com.ohmytv.core.agent.tools.task.AskUserTool
import com.ohmytv.core.agent.tools.task.FailTool
import com.ohmytv.core.agent.tools.task.FinishTool
import com.ohmytv.core.apps.TvAppPlugin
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
            LaunchAppTool(it.device, it.deniedLaunchPackages, it.installedApps, it.launches)
        },
        AgentToolDefinition(SetVolumeTool.SPEC) { SetVolumeTool(it.device) },
        AgentToolDefinition(WaitTool.SPEC) { WaitTool(it.device) },
        AgentToolDefinition(ScreenshotTool.SPEC) { ScreenshotTool(it.device, it.vision) },
        AgentToolDefinition(MediaStateTool.SPEC) { MediaStateTool(it.device) },
        AgentToolDefinition(AskUserTool.SPEC) { AskUserTool(it.questionGate) },
        AgentToolDefinition(AppGuideTool.SPEC) { AppGuideTool(it.plugins, it.device) },
        AgentToolDefinition(FinishTool.SPEC) { FinishTool(it.lastPlayback, it.device, it.launches) },
        AgentToolDefinition(FailTool.SPEC) { FailTool() },
    )

    /** 通用工具的规格；无论是否有激活插件都暴露给 LLM。 */
    val commonSpecs: List<LlmTool> = commonDefinitions.map { it.spec }

    /**
     * 激活插件对应的完整工具规格。
     *
     * [context] 中的 activePlugin 为 null 时只含通用工具
     * （纯通用 Agent 退化形态）。
     */
    fun specsFor(context: AgentToolContext): List<LlmTool> =
        definitionsFor(context).map { it.spec }

    /**
     * 插件专属工具到归属插件的映射。
     *
     * 当前前台不是该插件应用时，工具既不应进入 Schema，也不应被执行，
     * 否则模型会用影视仓的 play/search 去操作其他应用。
     * 同名工具按插件注册顺序先到先得。
     */
    fun pluginToolOwners(context: AgentToolContext): Map<String, TvAppPlugin> {
        val commonNames = commonDefinitions.map { it.spec.name }.toSet()
        val owners = LinkedHashMap<String, TvAppPlugin>()
        context.plugins.forEach { plugin ->
            plugin.toolDefinitions().forEach { factory ->
                val name = factory(context).spec.name
                if (name !in commonNames && name !in owners) {
                    owners[name] = plugin
                }
            }
        }
        return owners
    }

    /** 插件专属工具名集合。 */
    fun pluginToolNames(context: AgentToolContext): Set<String> =
        pluginToolOwners(context).keys

    /** 工具名到能力标签的映射；通用工具为 [AgentToolCapability.Generic]。 */
    fun capabilitiesFor(context: AgentToolContext): Map<String, AgentToolCapability> =
        definitionsFor(context).associate { it.spec.name to it.capability }

    /**
     * 具备起播或换源能力的工具名集合。
     *
     * 缓存模板化按此集合识别，不再硬编码插件工具名。
     */
    fun playbackToolNames(context: AgentToolContext): Set<String> =
        capabilitiesFor(context).filterValues {
            it == AgentToolCapability.PlaybackStart ||
                it == AgentToolCapability.PlaybackSwitchSource
        }.keys

    /** 生成运行时定义列表；实例化与 Schema 共用，避免漂移。 */
    private fun definitionsFor(context: AgentToolContext): List<AgentToolDefinition> {
        val pluginDefs = context.plugins
            .flatMap { plugin -> plugin.toolDefinitions().map { factory -> factory(context) } }
            // 插件之间或插件与通用工具同名时，保留先出现的一方，避免注册表被覆盖。
            .distinctBy { it.spec.name }
        return commonDefinitions + pluginDefs
    }

    fun instantiate(context: AgentToolContext): List<AgentTool> =
        definitionsFor(context).map { it.factory(context) }
}
