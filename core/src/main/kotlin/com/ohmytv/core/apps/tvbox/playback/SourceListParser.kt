package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes
import com.ohmytv.core.device.resourceName

/**
 * 解析详情页“快速搜索”打开的其他来源列表。
 *
 * 真实影视仓使用 `mGridView` + `tvName`，文本形如“来源┃线路  片名  集数”；
 * 假影视仓使用 `mock_source_item_*`。解析结果只包含脱敏后的展示字段。
 */
object SourceListParser {

    private const val REAL_GRID = "mGridView"
    private const val REAL_TITLE = "tvName"
    private const val REAL_SEARCH_SUMMARY = "mSearchTitle"
    private const val MOCK_SOURCE_PREFIX = "mock_source_item_"
    private const val MOCK_EMPTY = "mock_empty_result"
    private const val EMPTY_HINT_TEXT = "没有找到可以尝试选词重搜"
    private const val MOCK_SEPARATOR = " · "
    private val COLUMN_SEPARATOR = Regex("\\s{2,}")
    private const val MAX_SOURCES = 20

    fun parse(observation: Observation): SourceListSnapshot {
        val nodes = observation.flattenNodes()
        if (nodes.isEmpty()) {
            return SourceListSnapshot()
        }

        val emptyHint = nodes.any { node ->
            node.resourceName() == MOCK_EMPTY ||
                node.displayText()?.contains(EMPTY_HINT_TEXT) == true
        }
        val mockSources = parseMockSources(nodes)
        if (mockSources.isNotEmpty()) {
            return SourceListSnapshot(found = true, sources = mockSources)
        }

        val realSources = parseRealSources(nodes)
        if (realSources.isNotEmpty()) {
            return SourceListSnapshot(found = true, sources = realSources)
        }
        if (emptyHint) {
            return SourceListSnapshot(found = true, emptyHint = true)
        }
        return SourceListSnapshot()
    }

    /** 归一化来源名称：去掉“来源：”前缀、emoji 等前导符号，并脱敏。 */
    fun normalizeSourceName(text: String?): String? {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return null
        }
        val withoutPrefix = trimmed
            .removePrefix("来源:")
            .removePrefix("来源：")
            .trim()
        val cleaned = withoutPrefix.trimStart { !it.isLetterOrDigit() }
        return SensitiveTextRedactor.redact(cleaned)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun parseMockSources(nodes: List<UiNode>): List<SourceEntry> =
        nodes.filter { it.resourceName()?.startsWith(MOCK_SOURCE_PREFIX) == true }
            .sortedBy { it.resourceName()?.substringAfter(MOCK_SOURCE_PREFIX)?.toIntOrNull() ?: Int.MAX_VALUE }
            .mapNotNull { node ->
                val text = node.displayText() ?: return@mapNotNull null
                val name = text.substringBefore(MOCK_SEPARATOR).trim()
                val note = text.substringAfter(MOCK_SEPARATOR, "").trim().ifEmpty { null }
                val redacted = normalizeSourceName(name) ?: return@mapNotNull null
                SourceEntry(
                    name = redacted,
                    nodeId = node.nodeId,
                    note = SensitiveTextRedactor.redact(note),
                )
            }
            .take(MAX_SOURCES)

    private fun parseRealSources(nodes: List<UiNode>): List<SourceEntry> {
        val hasSearchSummary = nodes.any { it.resourceName() == REAL_SEARCH_SUMMARY }
        val hasSearchCardFields = nodes.any {
            it.resourceName() == "tvYear" || it.resourceName() == "tvNote"
        }
        // 普通搜索结果页也有 mGridViewWord（搜索词侧栏），只有 tvSearchWord 是快速搜索页的正向标记。
        val hasQuickSearchNav = nodes.any { it.resourceName() == "tvSearchWord" }
        if (hasSearchSummary && hasSearchCardFields && !hasQuickSearchNav) {
            // 普通搜索结果页：mSearchTitle + tvYear/tvNote，不是快速搜索页。
            return emptyList()
        }
        val grid = nodes.firstOrNull { it.resourceName() == REAL_GRID } ?: return emptyList()
        val gridPrefix = grid.nodeId + "."
        val titleNodes = nodes.filter { node ->
            node.resourceName() == REAL_TITLE &&
                node.nodeId.startsWith(gridPrefix) &&
                node.displayText()?.let { COLUMN_SEPARATOR.containsMatchIn(it) } == true
        }
        if (titleNodes.isEmpty()) {
            return emptyList()
        }
        val clickablePaths = nodes.filter { it.clickable }.mapTo(mutableSetOf()) { it.nodeId }
        return titleNodes
            .sortedBy { node ->
                node.nodeId.removePrefix(gridPrefix)
                    .substringBefore('.')
                    .toIntOrNull()
                    ?: Int.MAX_VALUE
            }
            .mapNotNull { titleNode ->
                val text = titleNode.displayText() ?: return@mapNotNull null
                val columns = text.split(COLUMN_SEPARATOR)
                val name = normalizeSourceName(columns.firstOrNull()) ?: return@mapNotNull null
                val cardPath = titleNode.nodeId.substringBeforeLast('.', "")
                val nodeId = when {
                    cardPath.isNotEmpty() && cardPath in clickablePaths -> cardPath
                    else -> titleNode.nodeId
                }
                SourceEntry(
                    name = name,
                    nodeId = nodeId,
                    title = SensitiveTextRedactor.redact(columns.getOrNull(1)),
                    note = columns.drop(2)
                        .joinToString(" ")
                        .trim()
                        .ifEmpty { null }
                        ?.let(SensitiveTextRedactor::redact),
                )
            }
            .take(MAX_SOURCES)
    }
}
