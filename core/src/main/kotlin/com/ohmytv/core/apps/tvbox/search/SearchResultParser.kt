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
    val emptyHint: Boolean = false,
)

/**
 * 从 UI 观测中解析搜索结果。
 *
 * 同时支持真实影视仓和假影视仓的 resource-id 后缀；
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

    private const val MOCK_SUMMARY = "mock_search_summary"
    private const val MOCK_EMPTY = "mock_empty_result"
    private const val MOCK_TITLE = "mock_result_title"
    private const val MOCK_BADGE = "mock_result_badge"
    private const val MOCK_CARD_PREFIX = "mock_result_item_"

    fun parse(observation: Observation): SearchUiSnapshot {
        val nodes = flatten(observation.nodes)
        if (nodes.isEmpty()) {
            return SearchUiSnapshot()
        }

        val summary = nodes.firstOrNull { it.resourceName() == REAL_SUMMARY }?.text?.trim()
            ?: nodes.firstOrNull { it.resourceName() == MOCK_SUMMARY }?.text?.trim()
        val summaryMatch = summary?.let { SUMMARY_PATTERN.find(it) }
        val resultCount = summaryMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
        val totalSources = summaryMatch?.groupValues?.getOrNull(2)?.toIntOrNull()
        val emptyHint = nodes.any {
            it.resourceName() == MOCK_EMPTY && (!it.text.isNullOrBlank() || !it.contentDescription.isNullOrBlank())
        }

        val cards = if (nodes.any { it.isMockCard() } || nodes.any { it.resourceName() == MOCK_TITLE }) {
            parseMockCards(nodes)
        } else {
            parseTvboxCards(nodes)
        }

        return SearchUiSnapshot(
            found = summaryMatch != null || emptyHint,
            resultCount = resultCount,
            totalSources = totalSources,
            cards = cards,
            emptyHint = emptyHint,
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

    private fun parseMockCards(nodes: List<UiNode>): List<SearchCard> {
        val containers = nodes.filter { it.isMockCard() }
        if (containers.isNotEmpty()) {
            return containers
                .sortedBy { it.resourceName()?.substringAfter(MOCK_CARD_PREFIX)?.toIntOrNull() ?: Int.MAX_VALUE }
                .mapNotNull { container ->
                    val prefix = container.nodeId + "."
                    val cardNodes = nodes.filter { it.nodeId.startsWith(prefix) }
                    buildMockCard(container.nodeId, cardNodes)
                }
                .take(MAX_CARDS)
        }

        // 卡片容器被省略时，按标题的父路径重建。
        return nodes.filter { it.resourceName() == MOCK_TITLE }
            .mapNotNull { titleNode ->
                val parentPath = titleNode.nodeId.substringBeforeLast('.', "")
                if (parentPath.isEmpty()) {
                    null
                } else {
                    buildMockCard(parentPath, nodes.filter { it.nodeId.startsWith("$parentPath.") })
                }
            }
            .take(MAX_CARDS)
    }

    private fun buildMockCard(cardPath: String, cardNodes: List<UiNode>): SearchCard? {
        val title = cardNodes.firstOrNull { it.resourceName() == MOCK_TITLE }?.displayText()
            ?: return null
        val badge = cardNodes.firstOrNull { it.resourceName() == MOCK_BADGE }?.displayText()
        return SearchCard(
            title = SensitiveTextRedactor.redact(title) ?: return null,
            source = SensitiveTextRedactor.redact(badge),
            note = null,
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

    private fun UiNode.isMockCard(): Boolean =
        resourceName()?.startsWith(MOCK_CARD_PREFIX) == true
}
