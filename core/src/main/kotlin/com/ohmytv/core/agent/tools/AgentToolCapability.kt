package com.ohmytv.core.agent.tools

/**
 * 工具声明的领域能力标签。
 *
 * 通用层按能力而非插件工具名识别领域语义（起播、换源），
 * 新增应用只需给工具打标签即可复用缓存占位等通用逻辑，无需改通用层。
 */
enum class AgentToolCapability {
    /** 通用工具，无领域语义。 */
    Generic,

    /** 起播能力：补默认剧集占位、cardNodeId 回退为关键词。 */
    PlaybackStart,

    /** 换源能力：与起播共用缓存占位。 */
    PlaybackSwitchSource,
}
