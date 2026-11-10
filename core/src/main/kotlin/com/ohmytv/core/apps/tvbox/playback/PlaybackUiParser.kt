package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes
import com.ohmytv.core.device.resourceName

/** 详情页中的一个剧集入口。 */
data class EpisodeEntry(
    /** 从 1 开始的剧集序号。 */
    val index: Int,
    val label: String,
    val nodeId: String,
    val bounds: Bounds,
    val focused: Boolean = false,
)

/** 详情页/播放页的结构化快照，只包含界面结构和脱敏文本。 */
data class PlaybackUiSnapshot(
    val detailVisible: Boolean = false,
    val playerVisible: Boolean = false,
    val fullscreen: Boolean = false,
    val title: String? = null,
    val source: String? = null,
    val episodes: List<EpisodeEntry> = emptyList(),
    val previewNodeId: String? = null,
    val playButtonNodeId: String? = null,
    /** 详情页“快速搜索”入口，换源时使用。 */
    val quickSearchNodeId: String? = null,
    val playerStateText: String? = null,
    val stateNodeId: String? = null,
)

/**
 * 从 UI 观测中解析详情页、剧集列表和播放页状态。
 *
 * 同时适配真实影视仓和假影视仓；文本字段一律脱敏，
 * `tvPlayUrl` 的原文不会进入快照。
 */
object PlaybackUiParser {

    private val DETAIL_IDS = setOf(
        "tvSite",
        "tvSeries",
        "previewPlayerPlace",
        "previewPlayer",
        "mVideoView",
        "tvQuickSearch",
        "tvPlayUrl",
        "mock_detail_title",
        "mock_episode_list",
        "mock_play_button",
    )
    private val PLAYER_IDS = setOf(
        "previewPlayer",
        "mVideoView",
        "mock_player_canvas",
        "mock_player_state",
        "mock_player_toggle",
    )
    private val PREVIEW_PRIORITY = listOf(
        "previewPlayer",
        "mVideoView",
        "previewPlayerPlace",
        "mock_player_canvas",
    )
    private val EPISODE_NUMBER_PATTERN = Regex("(\\d+)")
    private val MOCK_EPISODE_PREFIX = "mock_episode_"
    private val QUICK_SEARCH_IDS = setOf("tvQuickSearch", "mock_quick_search")

    fun parse(observation: Observation): PlaybackUiSnapshot {
        val nodes = observation.flattenNodes()
        if (nodes.isEmpty()) {
            return PlaybackUiSnapshot()
        }

        val detailVisible = nodes.any { it.resourceName() in DETAIL_IDS }
        val playerNodes = nodes.filter { it.resourceName() in PLAYER_IDS }
        val playerVisible = playerNodes.isNotEmpty()
        val screenBounds = screenBounds(nodes)
        val playerFullscreen = playerNodes.any { isFullscreen(it.bounds, screenBounds) }
        val mockPlayerVisible = playerNodes.any {
            it.resourceName() == "mock_player_canvas" || it.resourceName() == "mock_player_state"
        }

        val stateNode = nodes.firstOrNull { it.resourceName() == "mock_player_state" }
        val previewNode = PREVIEW_PRIORITY.firstNotNullOfOrNull { wanted ->
            nodes.firstOrNull { it.resourceName() == wanted }
        }
        val titleNode = nodes.firstOrNull { it.resourceName() == "tvName" }
            ?: nodes.firstOrNull { it.resourceName() == "mock_detail_title" }
        val sourceNode = nodes.firstOrNull { it.resourceName() == "tvSite" }
            ?: nodes.firstOrNull { it.resourceName() == "mock_source_name" }

        return PlaybackUiSnapshot(
            detailVisible = detailVisible,
            playerVisible = playerVisible,
            fullscreen = playerVisible && (mockPlayerVisible || playerFullscreen),
            title = redactNodeText(titleNode),
            source = redactNodeText(sourceNode),
            episodes = parseEpisodes(nodes),
            previewNodeId = previewNode?.nodeId,
            playButtonNodeId = nodes.firstOrNull { it.resourceName() == "mock_play_button" }?.nodeId,
            quickSearchNodeId = nodes.firstOrNull { it.resourceName() in QUICK_SEARCH_IDS }?.nodeId,
            playerStateText = stateNode?.displayText(),
            stateNodeId = stateNode?.nodeId,
        )
    }

    private fun parseEpisodes(nodes: List<UiNode>): List<EpisodeEntry> {
        val mockEpisodes = nodes.filter { it.resourceName()?.startsWith(MOCK_EPISODE_PREFIX) == true }
        if (mockEpisodes.isNotEmpty()) {
            return mockEpisodes
                .sortedBy { it.resourceName()?.substringAfter(MOCK_EPISODE_PREFIX)?.toIntOrNull() ?: Int.MAX_VALUE }
                .mapIndexedNotNull { position, node ->
                    val label = node.displayText() ?: return@mapIndexedNotNull null
                    val suffixIndex = node.resourceName()
                        ?.substringAfter(MOCK_EPISODE_PREFIX)
                        ?.toIntOrNull()
                    EpisodeEntry(
                        index = suffixIndex?.plus(1) ?: (position + 1),
                        label = SensitiveTextRedactor.redact(label).orEmpty(),
                        nodeId = node.nodeId,
                        bounds = node.bounds,
                        focused = node.focused,
                    )
                }
        }

        return nodes.filter { it.resourceName() == "tvSeries" }
            .sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
            .mapIndexedNotNull { position, node ->
                val label = node.displayText() ?: return@mapIndexedNotNull null
                val index = EPISODE_NUMBER_PATTERN.find(label)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.toIntOrNull()
                    ?: (position + 1)
                EpisodeEntry(
                    index = index,
                    label = SensitiveTextRedactor.redact(label).orEmpty(),
                    nodeId = node.nodeId,
                    bounds = node.bounds,
                    focused = node.focused,
                )
            }
    }

    private fun redactNodeText(node: UiNode?): String? {
        if (node == null) {
            return null
        }
        return SensitiveTextRedactor.redactNodeText(node.displayText(), node.resourceId)
    }

    private fun screenBounds(nodes: List<UiNode>): Bounds {
        var right = 0
        var bottom = 0
        nodes.forEach { node ->
            if (node.bounds.right > right) {
                right = node.bounds.right
            }
            if (node.bounds.bottom > bottom) {
                bottom = node.bounds.bottom
            }
        }
        return Bounds(0, 0, right, bottom)
    }

    private fun isFullscreen(bounds: Bounds, screen: Bounds): Boolean {
        val width = bounds.right - bounds.left
        val height = bounds.bottom - bounds.top
        if (width <= 0 || height <= 0 || screen.right <= 0 || screen.bottom <= 0) {
            return false
        }
        return width * 100L >= screen.right * 85L && height * 100L >= screen.bottom * 85L
    }
}
