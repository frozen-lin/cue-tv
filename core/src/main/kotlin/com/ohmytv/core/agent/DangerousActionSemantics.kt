package com.ohmytv.core.agent

/**
 * 插件贡献的声明式危险语义。
 *
 * 通用层只保留匹配引擎与安全关键逻辑（签名、去重、文案），
 * 插件按 [DangerousActionCategory] 声明自己的危险工具名关键字与领域词表，
 * 不实现分类逻辑，避免确认语义随插件漂移。
 */
data class DangerousActionSemantics(
    val category: DangerousActionCategory,
    /** 危险工具名关键字；对工具名做子串匹配。 */
    val toolNameKeywords: List<String> = emptyList(),
    /** 强动作短语；可在任意长度文本中出现。 */
    val strongPhrases: List<String> = emptyList(),
    /** 精确按钮标签；区分大小写前先统一小写。 */
    val exactLabels: Set<String> = emptySet(),
    /** 短标签关键词；只对很短的按钮文案生效。 */
    val shortLabelKeywords: List<String> = emptyList(),
)
