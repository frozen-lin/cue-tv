package com.ohmytv.core.apps.mgtv.tools

import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.device.flattenNodes

/** 节点展示文案：芒果TV 的结果卡片主要用 content-desc 标注标题。 */
internal fun UiNode.label(): String? =
    listOfNotNull(text, contentDescription)
        .map { it.trim() }
        .firstOrNull { it.isNotEmpty() }

internal fun Observation.labels(): List<Pair<UiNode, String>> =
    flattenNodes().mapNotNull { node -> node.label()?.let { node to it } }

/** 精确匹配优先，避免「会员中心」抢走「搜索」的模糊命中。 */
internal fun Observation.findLabel(label: String): UiNode? =
    labels().firstOrNull { (_, text) -> text == label }?.first
        ?: labels().firstOrNull { (_, text) ->
            text.startsWith(label) && text.length <= label.length + 4
        }?.first

/** 键盘字母节点：可点击的单个大写字母或数字。 */
internal fun Observation.findKey(key: String): UiNode? =
    labels().firstOrNull { (node, text) ->
        node.clickable && text.equals(key, ignoreCase = true) && text.length == 1
    }?.first

/** 片名候选：排除单字母键盘键与纯数字页码。 */
internal fun Observation.selectableTitles(): List<Pair<UiNode, String>> =
    labels().filter { (node, text) ->
        node.clickable && text.length >= 2 && !ASCII_ALPHANUMERIC.matches(text)
    }

private val ASCII_ALPHANUMERIC = Regex("[A-Za-z0-9]+")
