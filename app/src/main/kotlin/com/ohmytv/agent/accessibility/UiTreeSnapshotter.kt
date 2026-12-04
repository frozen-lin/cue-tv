package com.ohmytv.agent.accessibility

import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.UiObservationErrors
import com.ohmytv.core.device.UiNode
import com.ohmytv.protocol.DeviceLimits

/**
 * 把无障碍节点树转换为扁平可传输的观测。
 *
 * nodeId 使用从根节点出发的原始子节点下标路径（根为 `0`，第一个子节点为 `0.0`），
 * 即使中间节点因为不可见或没有可读信息被省略，路径仍然指向原始树中的位置。
 * 点击时服务端会用当前树重新解析路径，不使用过期坐标。
 */
internal object UiTreeSnapshotter {
    const val MAX_NODES: Int = DeviceLimits.MAX_OBSERVATION_NODES
    const val MAX_DEPTH: Int = DeviceLimits.MAX_NODE_PATH_SEGMENTS - 1
    const val MAX_FIELD_LENGTH: Int = DeviceLimits.MAX_EXPECTED_FIELD_LENGTH
    private const val ROOT_PATH: String = "0"

    fun snapshot(
        root: AccessibilityNode?,
        packageName: String?,
        timestampMs: Long,
    ): Observation {
        if (root == null) {
            return Observation(
                packageName = packageName,
                timestampMs = timestampMs,
                error = "无法读取当前界面，请确认无障碍服务已启用且电视屏幕已点亮",
            )
        }
        if (!root.isVisibleToUser) {
            root.recycle()
            return Observation(
                packageName = packageName,
                timestampMs = timestampMs,
                error = "当前界面不可见，请点亮电视屏幕后重试",
            )
        }

        val state = WalkState()
        val collected = mutableListOf<UiNode>()
        // walk 会在所有正常路径回收传入节点，包括根节点，避免重复回收。
        walk(root, ROOT_PATH, depth = 0, state = state, target = collected)

        return Observation(
            packageName = packageName,
            nodes = collected,
            timestampMs = timestampMs,
            truncated = state.truncated,
            error = if (collected.isEmpty()) UiObservationErrors.NO_ACCESSIBLE_NODES else null,
        )
    }

    private fun walk(
        node: AccessibilityNode,
        path: String,
        depth: Int,
        state: WalkState,
        target: MutableList<UiNode>,
    ) {
        if (state.count >= MAX_NODES) {
            state.truncated = true
            node.recycle()
            return
        }
        if (!node.isVisibleToUser) {
            node.recycle()
            return
        }

        // 密码字段不输出文本，避免 API Key 等凭证进入网页、Agent 和日志。
        val text = if (node.isPassword) null else normalize(node.text)
        val description = if (node.isPassword) null else normalize(node.contentDescription)
        val resourceId = normalize(node.viewIdResourceName)
        val className = normalize(node.className)
        val clickable = node.isClickable
        val focusable = node.isFocusable
        val focused = node.isFocused

        // 只保留有文本、标识或交互能力的节点，跳过纯布局容器。
        if (text != null || description != null || resourceId != null || clickable || focusable) {
            target += UiNode(
                nodeId = path,
                text = text,
                contentDescription = description,
                resourceId = resourceId,
                className = className,
                bounds = node.boundsInScreen,
                clickable = clickable,
                focused = focused,
            )
            state.count += 1
        }

        if (depth >= MAX_DEPTH) {
            if (node.childCount > 0) {
                state.truncated = true
            }
            node.recycle()
            return
        }

        val childCount = node.childCount
        for (index in 0 until childCount) {
            val child = node.child(index) ?: continue
            walk(child, "$path.$index", depth + 1, state, target)
        }
        node.recycle()
    }

    private fun normalize(value: String?): String? {
        val trimmed = value?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return null
        }
        if (trimmed.length <= MAX_FIELD_LENGTH) {
            return trimmed
        }
        // 避免在代理对中间截断，产生非法 Unicode 文本。
        var end = MAX_FIELD_LENGTH
        if (Character.isHighSurrogate(trimmed[end - 1]) && Character.isLowSurrogate(trimmed[end])) {
            end += 1
        }
        return trimmed.take(end)
    }

    private class WalkState {
        var count: Int = 0
        var truncated: Boolean = false
    }
}

/** 解析 `0.1.2` 形式的节点路径。 */
internal object NodePath {
    private const val MAX_PATH_LENGTH: Int = 200
    private const val MAX_SEGMENTS: Int = DeviceLimits.MAX_NODE_PATH_SEGMENTS

    fun parse(nodeId: String): List<Int>? {
        if (nodeId.isEmpty() || nodeId.length > MAX_PATH_LENGTH) {
            return null
        }
        val segments = nodeId.split('.')
        if (segments.isEmpty() || segments.size > MAX_SEGMENTS) {
            return null
        }
        val indices = segments.map { segment ->
            segment.toIntOrNull() ?: return null
        }
        if (indices.first() != 0 || indices.any { it < 0 }) {
            return null
        }
        return indices
    }
}

/** 按节点路径在当前 UI 树中重新定位节点。 */
internal object UiNodeLocator {
    /**
     * 返回路径指向的节点。调用方负责 recycle 返回值；
     * 中间节点在向下遍历时立即回收。
     */
    fun find(root: AccessibilityNode, path: List<Int>): AccessibilityNode? {
        var current = root
        for (index in path.drop(1)) {
            val next = current.child(index)
            current.recycle()
            if (next == null) {
                return null
            }
            current = next
        }
        return current
    }
}
