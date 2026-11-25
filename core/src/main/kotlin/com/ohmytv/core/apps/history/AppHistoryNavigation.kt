package com.ohmytv.core.apps.history

import com.ohmytv.core.device.Key
import com.ohmytv.core.device.Observation

/** 插件声明的历史入口知识；按键序列只用于逐步导航，不在非目标节点上确认。 */
data class AppHistoryNavigation(
    val entryLabels: List<String>,
    val menuKeys: List<Key> = emptyList(),
)

/** 历史页打开结果；[observation] 是完成后的最新界面，供 Agent 与网页直接复用。 */
data class AppHistoryOpenResult(
    val success: Boolean,
    val message: String,
    val observation: Observation? = null,
)
