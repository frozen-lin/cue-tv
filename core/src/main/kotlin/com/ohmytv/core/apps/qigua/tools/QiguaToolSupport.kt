package com.ohmytv.core.apps.qigua.tools

import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.device.flattenNodes

/** 节点展示文案：银河奇异果主要用 content-desc 标注菜单与卡片。 */
internal fun UiNode.label(): String? =
    listOfNotNull(text, contentDescription)
        .map { it.trim() }
        .firstOrNull { it.isNotEmpty() }

internal fun Observation.labels(): List<Pair<UiNode, String>> =
    flattenNodes().mapNotNull { node -> node.label()?.let { node to it } }

/** 精确匹配优先，避免「会员中心」抢走「搜索」的模糊命中。 */
internal fun Observation.findLabel(label: String): UiNode? =
    labels().firstOrNull { (_, text) -> text == label }?.first
        ?: labels().firstOrNull { (_, text) -> text.startsWith(label) && text.length <= label.length + 4 }?.first

/** 搜索联想词与结果卡片标题；两者都可直接点选。 */
internal fun Observation.selectableTitles(): List<Pair<UiNode, String>> =
    labels().filter { (node, text) -> node.clickable && text.length <= 40 }
