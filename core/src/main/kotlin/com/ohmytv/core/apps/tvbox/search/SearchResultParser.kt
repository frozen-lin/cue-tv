package com.ohmytv.core.apps.tvbox.search

import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.search.SearchCard

/** 一次界面观测中解析出的搜索结果状态。 */
data class SearchUiSnapshot(
    val found: Boolean = false,
    val resultCount: Int? = null,
    val totalSources: Int? = null,
    val cards: List<SearchCard> = emptyList(),
)

/**
 * 从 UI 观测中解析搜索结果。
 *
 * 只返回脱敏后的卡片字段，不暴露原始观测。
 */
object SearchResultParser {
    private val SUMMARY_PATTERN = Regex("搜索\\s*[（(](\\d+)\\s*/\\s*(\\d+)[)）]")
    const val MAX_CARDS: Int = 50

    private const val REAL_SUMMARY = "mSearchTitle"
    private const val REAL_GRID = "mGridView"
    private const val REAL_TITLE = "tvName"
    private const val REAL_SOURCE = "tvYear"
    private const val REAL_NOTE = "tvNote"

    fun parse(observation: Observation): SearchUiSnapshot {
        val nodes = flatten(observation.nodes)
        if (nodes.isEmpty()) {
            return SearchUiSnapshot()
        }

        val summary = nodes.firstOrNull { it.resourceName() == REAL_SUMMARY }?.text?.trim()
        val summaryMatch = summary?.let { SUMMARY_PATTERN.find(it) }
        val resultCount = summaryMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
        val totalSources = summaryMatch?.groupValues?.getOrNull(2)?.toIntOrNull()

        val cards = parseTvboxCards(nodes)

        return SearchUiSnapshot(
            found = summaryMatch != null,
            resultCount = resultCount,
            totalSources = totalSources,
            cards = cards,
        )
    }

    private fun parseTvboxCards(nodes: List<UiNode>): List<SearchCard> {
        val grid = nodes.firstOrNull { it.resourceName() == REAL_GRID }
        if (grid == null) {
            return parseTvboxCardsWithoutGrid(nodes)
        }

        val prefix = grid.nodeId + "."
        val grouped = LinkedHashMap<String, MutableList<UiNode>>()
        nodes.forEach { node ->
            if (node.nodeId == grid.nodeId || !node.nodeId.startsWith(prefix)) {
                return@forEach
            }
            val rest = node.nodeId.removePrefix(prefix)
            val cardIndex = rest.substringBefore('.')
            if (cardIndex.isEmpty()) {
                return@forEach
            }
            grouped.getOrPut("${grid.nodeId}.$cardIndex") { mutableListOf() } += node
        }

        return grouped.entries
            .sortedBy { it.key.substringAfterLast('.').toIntOrNull() ?: Int.MAX_VALUE }
            .mapNotNull { (cardPath, cardNodes) -> buildTvboxCard(cardPath, cardNodes) }
            .take(MAX_CARDS)
    }

    /** 缺少 mGridView 时退化为按 tvName 的父路径分组，保证字段变化时不至于完全失效。 */
    private fun parseTvboxCardsWithoutGrid(nodes: List<UiNode>): List<SearchCard> {
        return nodes.filter { it.resourceName() == REAL_TITLE }
            .mapNotNull { titleNode ->
                val parentPath = titleNode.nodeId.substringBeforeLast('.', "")
                if (parentPath.isEmpty()) {
                    null
                } else {
                    val siblings = nodes.filter { it.nodeId.startsWith("$parentPath.") }
                    buildTvboxCard(parentPath, siblings)
                }
            }
            .take(MAX_CARDS)
    }

    private fun buildTvboxCard(cardPath: String, cardNodes: List<UiNode>): SearchCard? {
        val title = cardNodes.firstOrNull { it.resourceName() == REAL_TITLE }
            ?.displayText()
            ?: return null
        val source = cardNodes.firstOrNull { it.resourceName() == REAL_SOURCE }?.displayText()
        val note = cardNodes.firstOrNull { it.resourceName() == REAL_NOTE }?.displayText()
        return SearchCard(
            title = SensitiveTextRedactor.redact(title) ?: return null,
            source = SensitiveTextRedactor.redact(source),
            note = SensitiveTextRedactor.redact(note),
            nodeId = cardPath,
        )
    }

    private fun flatten(nodes: List<UiNode>): List<UiNode> {
        val result = mutableListOf<UiNode>()
        fun visit(current: List<UiNode>) {
            current.forEach { node ->
                result += node
                if (node.children.isNotEmpty()) {
                    visit(node.children)
                }
            }
        }
        visit(nodes)
        return result
    }

    private fun UiNode.displayText(): String? =
        text?.trim()?.takeIf { it.isNotEmpty() } ?: contentDescription?.trim()?.takeIf { it.isNotEmpty() }

    private fun UiNode.resourceName(): String? =
        resourceId?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }

}
