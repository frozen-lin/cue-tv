package com.ohmytv.core.apps

import com.ohmytv.core.agent.DangerousActionSemantics
import com.ohmytv.core.agent.tools.AgentToolContext
import com.ohmytv.core.agent.tools.AgentToolDefinition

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

    /** 专属工具定义；工厂在工具实例化时调用，可访问设备网关等共享依赖。 */
    fun toolDefinitions(): List<(AgentToolContext) -> AgentToolDefinition> = emptyList()

    /**
     * 插件专属危险语义；默认空，表示只使用通用层词表。
     *
     * 插件只声明“什么是危险”，分类、签名与确认去重仍由通用层统一处理。
     */
    val dangerousSemantics: List<DangerousActionSemantics> get() = emptyList()
}
