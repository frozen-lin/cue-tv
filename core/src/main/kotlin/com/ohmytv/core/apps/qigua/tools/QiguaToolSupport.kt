package com.ohmytv.core.apps.qigua.tools

import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.device.flattenNodes
import com.ohmytv.core.device.resourceName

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

/**
 * 找到包含指定文案的最近可点击祖先。
 *
 * 搜索页的功能键（退格、清空）外层 `LinearLayout` 才可点击，文案挂在不可点击的子节点上，
 * 直接按文案取节点会点到不可点击的 `TextView`。
 */
internal fun Observation.clickableContainerOf(label: String): UiNode? {
    fun search(nodes: List<UiNode>): UiNode? {
        nodes.forEach { node ->
            if (node.clickable && node.children.any { it.label() == label }) {
                return node
            }
            search(node.children)?.let { return it }
        }
        return null
    }
    return search(nodes) ?: findLabel(label)?.takeIf { it.clickable }
}

/** 全键盘上的单个字母或数字键。 */
internal fun Observation.letterKey(char: Char): UiNode? =
    labels().firstOrNull { (node, text) ->
        node.clickable && text.length == 1 && text.equals(char.toString(), ignoreCase = true)
    }?.first

/** 联想词节点：银河奇异果用 search_left_guess_tv 标注。 */
internal fun Observation.guessTitles(): List<Pair<UiNode, String>> =
    labels().filter { (node, text) ->
        node.clickable && node.resourceName() == GUESS_RESOURCE_ID && text.isNotBlank()
    }

/** 搜索输入框当前文本；未输入时是提示语。 */
internal fun Observation.searchInputText(): String? =
    labels().firstOrNull { (node, _) -> node.resourceName() == INPUT_RESOURCE_ID }?.second

internal const val INPUT_RESOURCE_ID = "epg_search_left_cursor_tv"
internal const val INPUT_HINT = "长按左右键可快速移动"
internal const val GUESS_RESOURCE_ID = "search_left_guess_tv"
internal const val PROMO_CLOSE_LABEL = "按【返回键】关闭"
