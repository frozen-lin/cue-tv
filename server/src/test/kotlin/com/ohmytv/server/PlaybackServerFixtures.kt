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
        nodes += node(
            nodeId = "0.2",
            resourceId = "com.huawei.himovceie:id/previewPlayerPlace",
            className = "android.view.View",
            bounds = Bounds(75, 15, 795, 495),
        )
        repeat(episodeCount) { index ->
            nodes += node(
                nodeId = "0.4.$index",
                text = "${index + 1}",
                resourceId = "com.huawei.himovceie:id/tvSeries",
                bounds = Bounds(75 + index * 297, 674, 358 + index * 297, 749),
                focused = index == 0,
            )
        }
        return Observation(packageName = "com.huawei.himovceie", nodes = nodes)
    }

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
