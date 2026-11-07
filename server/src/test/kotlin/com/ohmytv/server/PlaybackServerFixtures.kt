package com.ohmytv.server

import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.search.SearchCard

/** 服务端播放测试用的共享 UI 结构，不包含任何播放地址。 */
internal object PlaybackServerFixtures {

    fun searchObservation(cards: List<SearchCard>): Observation {
        val nodes = mutableListOf<UiNode>()
        nodes += node(
            nodeId = "0.0",
            text = "搜索(${cards.size}/32)",
            resourceId = "com.huawei.himovceie:id/mSearchTitle",
            bounds = Bounds(0, 0, 400, 40),
        )
        nodes += node(
            nodeId = "0.2",
            resourceId = "com.huawei.himovceie:id/mGridView",
            className = "android.widget.GridView",
            bounds = Bounds(0, 80, 1920, 1080),
        )
        cards.forEachIndexed { index, card ->
            val cardPath = "0.2.$index"
            nodes += node(
                nodeId = cardPath,
                bounds = Bounds(75 + index * 300, 120, 350 + index * 300, 420),
                clickable = true,
            )
            nodes += node(
                nodeId = "$cardPath.0",
                text = card.source,
                resourceId = "com.huawei.himovceie:id/tvYear",
                bounds = Bounds(75 + index * 300, 130, 350 + index * 300, 160),
            )
            nodes += node(
                nodeId = "$cardPath.1",
                text = card.note,
                resourceId = "com.huawei.himovceie:id/tvNote",
                bounds = Bounds(75 + index * 300, 165, 350 + index * 300, 195),
            )
            nodes += node(
                nodeId = "$cardPath.2.1",
                text = card.title,
                resourceId = "com.huawei.himovceie:id/tvName",
                bounds = Bounds(75 + index * 300, 200, 350 + index * 300, 240),
            )
        }
        return Observation(packageName = "com.huawei.himovceie", nodes = nodes)
    }

    fun detailObservation(
        episodeCount: Int = 3,
        title: String = "庆余年",
        source: String = "来源：玩偶哥哥┃4K弹幕",
        quickSearch: Boolean = false,
        playerVisible: Boolean = false,
        fullscreen: Boolean = false,
    ): Observation {
        val nodes = mutableListOf<UiNode>()
        nodes += node(
            nodeId = "0.0",
            text = title,
            resourceId = "com.huawei.himovceie:id/tvName",
            bounds = Bounds(825, 15, 1845, 61),
        )
        nodes += node(
            nodeId = "0.1",
            text = source,
            resourceId = "com.huawei.himovceie:id/tvSite",
            bounds = Bounds(825, 69, 1200, 103),
        )
        if (playerVisible) {
            val bounds = if (fullscreen) Bounds(0, 0, 1920, 1080) else Bounds(75, 15, 795, 495)
            nodes += node(
                nodeId = "0.2",
                resourceId = "com.huawei.himovceie:id/previewPlayer",
                className = "android.widget.FrameLayout",
                bounds = bounds,
            )
            nodes += node(
                nodeId = "0.2.0",
                resourceId = "com.huawei.himovceie:id/mVideoView",
                className = "android.widget.FrameLayout",
                bounds = bounds,
            )
        } else {
            nodes += node(
                nodeId = "0.2",
                resourceId = "com.huawei.himovceie:id/previewPlayerPlace",
                className = "android.view.View",
                bounds = Bounds(75, 15, 795, 495),
            )
        }
        repeat(episodeCount) { index ->
            nodes += node(
                nodeId = "0.4.$index",
                text = "${index + 1}",
                resourceId = "com.huawei.himovceie:id/tvSeries",
                bounds = Bounds(75 + index * 297, 674, 358 + index * 297, 749),
                focused = index == 0,
            )
        }
        if (quickSearch) {
            nodes += node(
                nodeId = "0.10",
                text = "快速搜索",
                resourceId = "com.huawei.himovceie:id/tvQuickSearch",
                className = "android.widget.Button",
                bounds = Bounds(1600, 1000, 1880, 1060),
                clickable = true,
            )
        }
        return Observation(packageName = "com.huawei.himovceie", nodes = nodes)
    }

    /** 真实影视仓快速搜索页：mGridView + tvName 文本列。 */
    fun quickSearchObservation(sources: List<String>): Observation {
        val nodes = mutableListOf<UiNode>()
        nodes += node(
            nodeId = "0.1",
            text = "庆余年",
            resourceId = "com.huawei.himovceie:id/tvSearchWord",
            bounds = Bounds(30, 105, 270, 169),
            clickable = true,
        )
        nodes += node(
            nodeId = "0.2",
            resourceId = "com.huawei.himovceie:id/mGridView",
            className = "android.widget.GridView",
            bounds = Bounds(270, 105, 1920, 1080),
        )
        sources.forEachIndexed { index, source ->
            val cardPath = "0.2.$index"
            nodes += node(
                nodeId = cardPath,
                bounds = Bounds(294, 300 + index * 70, 1880, 370 + index * 70),
                clickable = true,
            )
            nodes += node(
                nodeId = "$cardPath.0",
                text = "$source  庆余年 第一季  完结",
                resourceId = "com.huawei.himovceie:id/tvName",
                bounds = Bounds(294, 300 + index * 70, 1880, 370 + index * 70),
            )
        }
        return Observation(packageName = "com.huawei.himovceie", nodes = nodes)
    }

    /** 快速搜索空状态。 */
    fun quickSearchEmptyObservation(): Observation = Observation(
        packageName = "com.huawei.himovceie",
        nodes = listOf(
            node(
                nodeId = "0.0",
                text = "其他数据源中的相关资源, 没有找到可以尝试选词重搜",
                bounds = Bounds(443, 166, 1477, 208),
            ),
        ),
    )

    private fun node(
        nodeId: String,
        text: String? = null,
        resourceId: String? = null,
        className: String? = "android.widget.TextView",
        bounds: Bounds,
        clickable: Boolean = false,
        focused: Boolean = false,
    ): UiNode = UiNode(
        nodeId = nodeId,
        text = text,
        resourceId = resourceId,
        className = className,
        bounds = bounds,
        clickable = clickable,
        focused = focused,
    )
}
