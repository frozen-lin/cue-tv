package com.ohmytv.core.agent

import com.ohmytv.core.device.ActionResult
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes
import kotlinx.coroutines.CancellationException

/** 可自动关闭的弹窗类型。 */
enum class PopupKind {
    ADVERTISEMENT,
    UPDATE,
    RATING,
}

/**
 * 一次弹窗识别结果。
 *
 * [closeNode] 为空表示识别到弹窗但没有白名单内的安全关闭按钮，
 * 此时必须交给 Agent 或用户处理，不能自动点击安装、更新、购买等按钮。
 */
data class PopupMatch(
    val kind: PopupKind,
    val reason: String,
    val closeNode: UiNode? = null,
    val closeText: String? = null,
) {
    val canClose: Boolean
        get() = closeNode != null

    /** 稳定签名，避免同一弹窗反复尝试关闭。 */
    val signature: String
        get() = "${kind.name}:${closeNode?.nodeId ?: "-"}:${closeText ?: "-"}"
}

/**
 * 识别广告、更新和评分弹窗，并只在白名单文案中选择关闭按钮。
 *
 * 白名单：关闭、取消、跳过、以后再说、暂不更新、我知道了、关闭广告、跳过广告。
 * 绝不把安装、立即更新、升级、购买、支付、登录等按钮当作关闭按钮。
 */
object PopupClassifier {

    fun classify(observation: Observation): PopupMatch? {
        val nodes = observation.flattenNodes()
        val texts = nodes.mapNotNull { node ->
            node.displayText()?.trim()?.takeIf { it.isNotEmpty() }
        }
        val kind = detectKind(texts) ?: return null
        val closeNode = findCloseNode(nodes)
        return PopupMatch(
            kind = kind,
            reason = "检测到${kindLabel(kind)}",
            closeNode = closeNode,
            closeText = closeNode?.displayText()?.trim(),
        )
    }

    fun kindLabel(kind: PopupKind): String = when (kind) {
        PopupKind.ADVERTISEMENT -> "广告弹窗"
        PopupKind.UPDATE -> "更新弹窗"
        PopupKind.RATING -> "评分弹窗"
    }

    private fun detectKind(texts: List<String>): PopupKind? {
        texts.forEach { raw ->
            val text = raw.lowercase()
            if (UPDATE_STRONG.any { it in text }) {
                return PopupKind.UPDATE
            }
            if (RATING_STRONG.any { it in text }) {
                return PopupKind.RATING
            }
            if (AD_STRONG.any { it in text }) {
                return PopupKind.ADVERTISEMENT
            }
            val label = raw.trim()
            if (label.length <= MAX_SHORT_LABEL_LENGTH) {
                if (text in UPDATE_EXACT) return PopupKind.UPDATE
                if (text in RATING_EXACT) return PopupKind.RATING
                if (text in AD_EXACT) return PopupKind.ADVERTISEMENT
            }
        }
        return null
    }

    private fun findCloseNode(nodes: List<UiNode>): UiNode? = nodes
        .asSequence()
        .filter { node ->
            val text = node.displayText()?.trim() ?: return@filter false
            text.lowercase() in ALLOWED_CLOSE_LABELS
        }
        .sortedWith(
            compareByDescending<UiNode> { it.clickable }
                .thenBy { nodeArea(it) },
        )
        .firstOrNull()

    private fun nodeArea(node: UiNode): Long =
        (node.bounds.right - node.bounds.left).toLong() *
            (node.bounds.bottom - node.bounds.top)

    private const val MAX_SHORT_LABEL_LENGTH: Int = 6

    private val ALLOWED_CLOSE_LABELS: Set<String> = setOf(
        "关闭", "取消", "跳过", "以后再说", "暂不更新", "我知道了",
        "关闭广告", "跳过广告", "以后", "暂不", "×", "✕", "x",
        "close", "cancel", "skip", "later",
    )

    private val AD_STRONG = listOf(
        "广告推广", "赞助广告", "第三方广告", "广告倒计时", "广告内容", "赞助内容",
    )
    private val AD_EXACT = setOf("广告", "推广", "赞助")
    private val UPDATE_STRONG = listOf(
        "发现新版本", "版本更新", "版本升级", "立即更新", "新版本",
    )
    private val UPDATE_EXACT = setOf("更新")
    private val RATING_STRONG = listOf(
        "给个好评", "喜欢这个应用吗", "给我们评分", "五星好评", "请给我们评分",
    )
    private val RATING_EXACT = setOf("评分", "好评")
}

/** 一次弹窗关闭尝试的结果。 */
data class PopupCloseResult(
    val attempted: Boolean,
    val closed: Boolean,
    val match: PopupMatch?,
    val observation: Observation?,
    val summary: String,
)

/**
 * 在 Agent 执行动作前尝试关闭当前弹窗。
 *
 * 关闭广告、更新和评分弹窗不属于危险操作，不需要确认；
 * 找不到白名单关闭按钮时不做任何设备动作，交给 Agent 或用户处理。
 */
class PopupCloser(
    private val device: DeviceGateway,
) {

    suspend fun closeIfPresent(observation: Observation): PopupCloseResult {
        val match = PopupClassifier.classify(observation)
            ?: return PopupCloseResult(
                attempted = false,
                closed = false,
                match = null,
                observation = null,
                summary = "没有可关闭的弹窗",
            )
        val closeNode = match.closeNode
            ?: return PopupCloseResult(
                attempted = false,
                closed = false,
                match = match,
                observation = null,
                summary = "${match.reason}，但没有安全的关闭按钮",
            )
        val result = try {
            device.tap(
                nodeId = closeNode.nodeId,
                expectedText = closeNode.displayText(),
                expectedResourceId = closeNode.resourceId,
                expectedBounds = closeNode.bounds,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            ActionResult(success = false, error = "点击关闭按钮失败")
        }
        if (!result.success) {
            return PopupCloseResult(
                attempted = true,
                closed = false,
                match = match,
                observation = null,
                summary = "关闭${PopupClassifier.kindLabel(match.kind)}失败：" +
                    (result.error ?: "点击失败"),
            )
        }
        val after = try {
            device.observe()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        return PopupCloseResult(
            attempted = true,
            closed = true,
            match = match,
            observation = after,
            summary = "已关闭${PopupClassifier.kindLabel(match.kind)}",
        )
    }
}
