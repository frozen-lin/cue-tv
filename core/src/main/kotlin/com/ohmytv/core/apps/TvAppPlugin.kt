package com.ohmytv.core.apps

import com.ohmytv.core.agent.DangerousActionSemantics
import com.ohmytv.core.agent.tools.AgentToolContext
import com.ohmytv.core.agent.tools.AgentToolDefinition
import com.ohmytv.core.apps.history.AppHistoryNavigation
import com.ohmytv.core.device.SensitiveFieldPatterns
import com.ohmytv.core.playback.PlaybackDependencies
import com.ohmytv.core.playback.PlaybackOrchestratorPort

/**
 * 单个电视应用插件。
 *
 * 插件只提供纯 JVM 定义，不依赖 Android；运行时装配由宿主完成。
 * 知识与工具正交：[guide] 是按需加载的应用操作知识，[toolDefinitions]
 * 贡献专属工具；两者都可为空，通用工具（观测、动作）对所有插件可用。
 */
interface TvAppPlugin {
    /** 稳定标识，用于缓存环境键与日志；小写连字符。 */
    val id: String

    /** 显示名，注入提示词与状态页，例如「影视仓」。 */
    val displayName: String

    /** 受控别名；任务文本只按显示名与这里的别名识别显式应用。 */
    val aliases: List<String> get() = emptyList()

    /** 包名候选，按优先级排列；命中任一即视为该应用已安装。 */
    val packageCandidates: List<String>

    /**
     * 远程搜索服务端口；null 表示该应用不提供远程搜索能力。
     *
     * 端口属于应用身份知识，由插件自持，通用层与配置层不再写死。
     */
    val searchPort: Int? get() = null

    /** 应用操作知识，模型通过 app_guide 工具按需加载；为空表示无专属知识。 */
    val guide: String? get() = null

    /**
     * 按键导航要点。
     *
     * 与 [guide] 的分工：guide 是完整操作知识，由 app_guide 按需加载；
     * navigationHints 是简短导航事实，当前前台命中本应用时自动注入执行提示，
     * 用于界面对无障碍不可读、只能靠遥控器按键操作的应用。
     */
    val navigationHints: String? get() = null

    /** 历史页入口知识；为空表示该插件不提供历史能力。 */
    val historyNavigation: AppHistoryNavigation? get() = null
    /** 专属工具定义；工厂在工具实例化时调用，可访问设备网关等共享依赖。 */
    fun toolDefinitions(): List<(AgentToolContext) -> AgentToolDefinition> = emptyList()

    /**
     * 插件专属危险语义；默认空，表示只使用通用层词表。
     *
     * 插件只声明“什么是危险”，分类、签名与确认去重仍由通用层统一处理。
     */
    val dangerousSemantics: List<DangerousActionSemantics> get() = emptyList()

    /**
     * 插件专属敏感字段模式；默认空，字段级脱敏只保留通用层框架。
     *
     * 资源 ID 命中时整段文本不进入观测；裸字段名命中时连取值一起隐藏。
     */
    val sensitiveFields: SensitiveFieldPatterns get() = SensitiveFieldPatterns.EMPTY

    /**
     * 插件提供的确定性播放编排端口；返回 null 表示该插件无播放能力。
     *
     * 宿主把设备、搜索网关、时钟和目标包名打包成 [PlaybackDependencies]，
     * 插件据此构造自己的实现，通用层不再写死具体编排器。
     */
    fun playbackOrchestratorPort(deps: PlaybackDependencies): PlaybackOrchestratorPort? = null

    /**
     * 是否提供确定性起播编排；默认应用候选项只接受声明为 true 的插件。
     *
     * 专属 play 工具不等于确定性编排，因此不能复用 [PluginCapability.PLAYBACK]。
     */
    val supportsDeterministicPlayback: Boolean get() = false

    /** 插件对外声明的能力标识；网页按能力渲染插件区块。 */
    val capabilities: List<PluginCapability> get() = emptyList()

    /** 受控图标标识，例如 "tv"；为空时网页使用默认图标。 */
    val icon: String? get() = null
}

/** 插件能力标识；字符串值是网页契约的一部分。 */
enum class PluginCapability(val id: String) {
    SEARCH("search"),
    PLAYBACK("playback"),
    SWITCH_SOURCE("switchSource"),
    LAUNCH_APP("launchApp"),
    HISTORY("history"),
}
