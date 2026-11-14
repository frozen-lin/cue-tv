package com.ohmytv.core.cache

import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.ScreenSize
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes
import com.ohmytv.core.device.resourceName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlin.math.abs

/**
 * 归一化到屏幕比例的矩形。回放时用它重新定位节点，
 * 避免直接复用旧坐标导致点错位置。
 */
@Serializable
data class RelativeBounds(
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
)

/**
 * 缓存的选择器描述。
 *
 * 解析优先级：resource-id > content-desc > text > 相对位置。
 * 高优先级字段无法命中时会继续尝试低优先级字段；全部失败则返回 null，
 * 由回放器立即回退慢路径。
 */
@Serializable
data class CachedSelector(
    val resourceId: String? = null,
    val contentDescription: String? = null,
    val text: String? = null,
    val relativeBounds: RelativeBounds? = null,
) {
    fun resolve(observation: Observation, screenSize: ScreenSize?): UiNode? {
        val nodes = observation.flattenNodes()
        if (nodes.isEmpty()) {
            return null
        }
        resourceId?.let { id ->
            val name = id.substringAfterLast('/')
            val matches = nodes.filter {
                it.resourceId == id || it.resourceName() == name
            }
            if (matches.isNotEmpty()) {
                return disambiguate(matches, screenSize)
            }
        }
        contentDescription?.let { description ->
            val matches = nodes.filter { it.contentDescription?.trim() == description }
            pickBest(matches)?.let { return it }
        }
        text?.let { value ->
            val matches = nodes.filter {
                it.text?.trim() == value || it.displayText() == value
            }
            pickBest(matches)?.let { return it }
        }
        val relative = relativeBounds
        if (relative != null && screenSize != null) {
            return nodes
                .map { node -> node to distance(relative, node.relativeTo(screenSize)) }
                .filter { (_, distance) -> distance <= RELATIVE_TOLERANCE }
                .sortedWith(compareBy({ (_, distance) -> distance }, { (node, _) -> node.area() }))
                .firstOrNull()
                ?.first
        }
        return null
    }

    /**
     * 同一 resource-id 可能被列表项共享。此时必须结合文本、content-desc
     * 或相对位置消歧；无法唯一确定时返回 null，让回放回退慢路径。
     */
    private fun disambiguate(matches: List<UiNode>, screenSize: ScreenSize?): UiNode? {
        if (matches.size == 1) {
            return matches.first()
        }
        text?.let { value ->
            val byText = matches.filter {
                it.text?.trim() == value || it.displayText() == value
            }
            if (byText.size == 1) {
                return byText.first()
            }
        }
        contentDescription?.let { description ->
            val byDescription = matches.filter { it.contentDescription?.trim() == description }
            if (byDescription.size == 1) {
                return byDescription.first()
            }
        }
        val relative = relativeBounds
        if (relative != null && screenSize != null) {
            val ranked = matches
                .map { node -> node to distance(relative, node.relativeTo(screenSize)) }
                .filter { (_, distance) -> distance <= RELATIVE_TOLERANCE }
                .sortedBy { (_, distance) -> distance }
            if (ranked.size == 1) {
                return ranked.first().first
            }
            if (ranked.size > 1 && ranked[0].second + UNIQUE_MARGIN < ranked[1].second) {
                return ranked.first().first
            }
        }
        return null
    }

    private fun pickBest(nodes: List<UiNode>): UiNode? =
        nodes.firstOrNull { it.focused }
            ?: nodes.firstOrNull { it.clickable }
            ?: nodes.firstOrNull()

    private fun UiNode.area(): Long =
        (bounds.right - bounds.left).toLong() * (bounds.bottom - bounds.top).toLong()

    private fun distance(a: RelativeBounds, b: RelativeBounds): Double =
        abs(a.left - b.left) + abs(a.top - b.top) +
            abs(a.right - b.right) + abs(a.bottom - b.bottom)

    companion object {
        /** 四边比例差之和的容差，约等于轻微布局偏移。 */
        const val RELATIVE_TOLERANCE: Double = 0.15

        /** 多个候选时，最接近者需要领先第二名的比例差。 */
        const val UNIQUE_MARGIN: Double = 0.02

        fun fromNode(
            node: UiNode,
            screenSize: ScreenSize?,
            variables: Map<String, String> = emptyMap(),
        ): CachedSelector {
            val safeText = if (containsVariable(node.text, variables)) {
                null
            } else {
                SensitiveTextRedactor.redactNodeText(node.text, node.resourceId)
            }
            val safeDescription = if (containsVariable(node.contentDescription, variables)) {
                null
            } else {
                SensitiveTextRedactor.redact(node.contentDescription)
            }
            val safeResourceId = SensitiveTextRedactor
                .redactNodeText(node.resourceId, node.resourceId)
                ?.takeIf { it != SensitiveTextRedactor.MASK }
            return CachedSelector(
                resourceId = safeResourceId,
                contentDescription = safeDescription,
                text = safeText,
                relativeBounds = screenSize?.let { node.relativeTo(it) },
            )
        }

        private fun containsVariable(text: String?, variables: Map<String, String>): Boolean =
            text != null && variables.values.any { value ->
                value.isNotBlank() && text.contains(value)
            }
    }
}

private fun UiNode.relativeTo(screenSize: ScreenSize): RelativeBounds {
    val width = screenSize.width.toDouble().coerceAtLeast(1.0)
    val height = screenSize.height.toDouble().coerceAtLeast(1.0)
    return RelativeBounds(
        left = bounds.left / width,
        top = bounds.top / height,
        right = bounds.right / width,
        bottom = bounds.bottom / height,
    )
}

/** 回放每一步前要求当前界面满足的锚点。 */
@Serializable
data class ExpectedAnchor(
    val resourceId: String? = null,
    val text: String? = null,
    val focused: Boolean? = null,
    val mediaState: String? = null,
) {
    fun isEmpty(): Boolean =
        resourceId == null && text == null && focused == null && mediaState == null

    fun matches(observation: Observation, currentMediaState: MediaState?): Boolean {
        val nodes = observation.flattenNodes()
        if (resourceId != null) {
            val name = resourceId.substringAfterLast('/')
            val found = nodes.any {
                it.resourceId == resourceId || it.resourceName() == name
            }
            if (!found) {
                return false
            }
        }
        if (text != null) {
            val found = nodes.any { node ->
                val display = node.displayText()
                display != null && display.contains(text)
            }
            if (!found) {
                return false
            }
        }
        if (focused != null && nodes.any { it.focused } != focused) {
            return false
        }
        if (mediaState != null) {
            val actual = mediaStateOf(currentMediaState)
            if (actual != null && !actual.equals(mediaState, ignoreCase = true)) {
                return false
            }
        }
        return true
    }

    private fun mediaStateOf(state: MediaState?): String? =
        state?.playbackState?.name?.lowercase()
}

/** 缓存失效判断所需的环境信息。 */
@Serializable
data class TaskCacheEnvironment(
    /** 激活插件 id；未激活时为 null。旧缓存无此字段，会被新环境键判为失效。 */
    val pluginId: String? = null,
    val targetPackageName: String? = null,
    val targetAppVersion: String? = null,
    val uiFingerprint: String? = null,
    val screenWidth: Int? = null,
    val screenHeight: Int? = null,
) {
    fun matches(other: TaskCacheEnvironment): Boolean {
        if (pluginId != other.pluginId) {
            return false
        }
        if (targetPackageName != other.targetPackageName) {
            return false
        }
        // 缓存记录时没有版本信息则不做版本约束；记录后有版本时必须一致。
        if (targetAppVersion != null && targetAppVersion != other.targetAppVersion) {
            return false
        }
        if (uiFingerprint != null && uiFingerprint != other.uiFingerprint) {
            return false
        }
        if (screenWidth != null && screenWidth != other.screenWidth) {
            return false
        }
        if (screenHeight != null && screenHeight != other.screenHeight) {
            return false
        }
        return true
    }
}

/** 缓存轨迹中的一个动作步骤。 */
@Serializable
data class CachedStep(
    val toolName: String,
    val arguments: JsonObject = JsonObject(emptyMap()),
    val selector: CachedSelector? = null,
    val anchor: ExpectedAnchor? = null,
)

/** 快路径回放成功时返回给用户的展示信息，已脱敏。 */
@Serializable
data class TaskCacheResult(
    val summary: String = "任务完成",
    val title: String? = null,
    val source: String? = null,
    val episode: Int? = null,
    val playbackState: String? = null,
)

/** 成功路径缓存条目。 */
@Serializable
data class TaskCacheEntry(
    val intent: String,
    /** 归一化后的意图骨架，用于确定性匹配。 */
    val normalizedIntent: String,
    val keywords: List<String> = emptyList(),
    val variables: Map<String, String> = emptyMap(),
    val pluginId: String? = null,
    val targetPackageName: String,
    val targetAppVersion: String? = null,
    val uiFingerprint: String? = null,
    val screenWidth: Int? = null,
    val screenHeight: Int? = null,
    val steps: List<CachedStep> = emptyList(),
    val finalAnchor: ExpectedAnchor? = null,
    val result: TaskCacheResult = TaskCacheResult(),
    val successCount: Int = 1,
    val failureCount: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    fun environment(): TaskCacheEnvironment = TaskCacheEnvironment(
        pluginId = pluginId,
        targetPackageName = targetPackageName,
        targetAppVersion = targetAppVersion,
        uiFingerprint = uiFingerprint,
        screenWidth = screenWidth,
        screenHeight = screenHeight,
    )
}

/** 匹配成功的结果，[variables] 已合并当前意图中的变量。 */
data class TaskCacheMatch(
    val entry: TaskCacheEntry,
    val score: Double,
    val variables: Map<String, String>,
)

/** 缓存命中、回退、保存和失效事件；只用于日志和测试，不包含凭证。 */
sealed interface TaskCacheEvent {
    data class Hit(val score: Double) : TaskCacheEvent

    data class Fallback(val reason: String) : TaskCacheEvent

    data class Saved(val steps: Int) : TaskCacheEvent

    data class Invalidated(val reason: String) : TaskCacheEvent
}
