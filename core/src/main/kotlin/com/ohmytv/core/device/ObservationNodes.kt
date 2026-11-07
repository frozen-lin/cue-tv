package com.ohmytv.core.device

/** 把树形观测展开成深度优先的节点列表。 */
fun Observation.flattenNodes(): List<UiNode> {
    val result = mutableListOf<UiNode>()
    fun visit(nodes: List<UiNode>) {
        nodes.forEach { node ->
            result += node
            if (node.children.isNotEmpty()) {
                visit(node.children)
            }
        }
    }
    visit(nodes)
    return result
}

/** 取 resource-id 的最后一段，便于兼容影视仓包名和版本变化。 */
fun UiNode.resourceName(): String? =
    resourceId?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }

/** 节点可展示文本：优先 text，其次 content-desc。 */
fun UiNode.displayText(): String? =
    text?.trim()?.takeIf { it.isNotEmpty() }
        ?: contentDescription?.trim()?.takeIf { it.isNotEmpty() }
