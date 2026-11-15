package com.ohmytv.core.agent

import com.ohmytv.core.agent.DangerousActionSemantics
import com.ohmytv.core.agent.tools.AgentToolCatalog
import com.ohmytv.core.agent.tools.AgentToolContext
import com.ohmytv.core.agent.tools.AgentToolRegistry
import com.ohmytv.core.apps.TvAppPlugin
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.EmptyInstalledAppsProvider
import com.ohmytv.core.device.InstalledAppsProvider
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.playback.PlaybackRunner
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.vision.VisionClient

private const val MAX_ARGUMENTS_SUMMARY_LENGTH: Int = 200

/**
 * 固定工具执行器的公共入口。
 *
 * 具体实现按领域拆分在 `agent.tools` 子包中，本类只负责装配依赖和暴露
 * 稳定接口；所有参数在调用设备前校验，失败返回结构化结果而不是抛出。
 */
class AgentTools(
    device: DeviceGateway,
    search: SearchGateway? = null,
    playback: PlaybackRunner? = null,
    config: AgentConfig = AgentConfig(),
    deniedLaunchPackages: Set<String> = emptySet(),
    /** 已安装可启动应用清单；平台层未注入时 launch_app 只能按包名启动。 */
    installedApps: InstalledAppsProvider = EmptyInstalledAppsProvider,
    isActive: () -> Boolean = { true },
    /** 可选视觉模型；未配置时截图和观测仍返回结构化说明。 */
    vision: VisionClient? = null,
    /** 可选提问门；未配置时 ask_user 返回结构化错误。 */
    questionGate: AgentQuestionGate = UnavailableQuestionGate,
    /** 主插件（提供检索/起播的应用）；为 null 时只有通用工具可用。 */
    activePlugin: TvAppPlugin? = null,
    /** 已安装并可用的全部插件；为空时退化为只有主插件。 */
    activePlugins: List<TvAppPlugin> = emptyList(),
    /** 读取 AgentLoop 当前持有的最近一次起播结果。 */
    lastPlayback: () -> com.ohmytv.core.playback.PlaybackResult? = { null },
) {
    private val context = AgentToolContext(
        device = device,
        search = search,
        playback = playback,
        config = config,
        deniedLaunchPackages = deniedLaunchPackages,
        installedApps = installedApps,
        isActive = isActive,
        vision = vision,
        questionGate = questionGate,
        activePlugin = activePlugin,
        activePlugins = activePlugins,
        lastPlayback = lastPlayback,
    )

    private val registry = AgentToolRegistry.create(context)

    private val allSpecs: List<com.ohmytv.core.llm.LlmTool> =
        com.ohmytv.core.agent.tools.AgentToolCatalog.specsFor(context)

    /** 插件专属工具到归属插件的映射；执行前按前台应用校验。 */
    private val pluginOwners: Map<String, TvAppPlugin> =
        AgentToolCatalog.pluginToolOwners(context)

    /**
     * 当前可用的工具规格。
     *
     * 当前前台不是插件应用时隐藏插件工具，避免模型用影视仓的 play/search
     * 去操作其他应用。
     */
    fun specs(observation: com.ohmytv.core.device.Observation?): List<com.ohmytv.core.llm.LlmTool> =
        allSpecs.filter { spec ->
            val owner = pluginOwners[spec.name] ?: return@filter true
            isPluginAppForeground(owner, observation)
        }

    /** 前台包名落在插件候选内时才允许该插件的工具。 */
    private fun isPluginAppForeground(
        plugin: TvAppPlugin,
        observation: com.ohmytv.core.device.Observation?,
    ): Boolean {
        val foreground = observation?.packageName ?: return true
        return foreground in plugin.packageCandidates
    }

    /** 具备起播/换源能力的工具名；缓存模板化按此识别。 */
    val playbackToolNames: Set<String> =
        AgentToolCatalog.playbackToolNames(context)

    /** 激活插件声明的危险语义；分类器据此扩展词表。 */
    val dangerousSemantics: List<DangerousActionSemantics> =
        activePlugin?.dangerousSemantics.orEmpty()

    suspend fun execute(call: AgentToolCall, observation: Observation): AgentToolResult {
        val owner = pluginOwners[call.name]
        if (owner != null && !isPluginAppForeground(owner, observation)) {
            return AgentToolResult(
                toolName = call.name,
                success = false,
                summary = "当前前台是 ${observation.packageName}，不是${owner.displayName}；" +
                    "该工具不可用，请用通用界面操作。",
            )
        }
        return registry.execute(call, observation)
    }

    /** 生成可写入提示词和审计日志的参数摘要；已脱敏。 */
    fun argumentsSummary(call: AgentToolCall): String {
        val raw = call.arguments.toString()
        val redacted = SensitiveTextRedactor.redact(raw) ?: ""
        return if (redacted.length <= MAX_ARGUMENTS_SUMMARY_LENGTH) {
            redacted
        } else {
            redacted.take(MAX_ARGUMENTS_SUMMARY_LENGTH) + "…"
        }
    }
}
