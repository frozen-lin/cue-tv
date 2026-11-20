package com.ohmytv.core.apps.tvbox.tools

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentToolContext
import com.ohmytv.core.agent.tools.booleanOrDefault
import com.ohmytv.core.agent.tools.failure
import com.ohmytv.core.agent.tools.intOrNull
import com.ohmytv.core.agent.tools.playbackSummary
import com.ohmytv.core.agent.tools.redact
import com.ohmytv.core.agent.tools.stringOrNull
import com.ohmytv.core.agent.tools.validateKeyword
import com.ohmytv.core.agent.tools.validateNodeId
import com.ohmytv.core.playback.PlaybackRequest
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.protocol.DeviceLimits
import kotlinx.serialization.json.JsonObject

/** play 与 switch_source 共用的起播逻辑，负责回写最近一次起播结果。 */
internal class PlaybackStartOperation(
    private val context: AgentToolContext,
) {
    suspend fun run(
        toolName: String,
        arguments: JsonObject,
        switchSource: Boolean,
    ): AgentToolResult {
        val keyword = arguments.stringOrNull("keyword")
        val cardNodeId = arguments.stringOrNull("cardNodeId")
        if (keyword == null && cardNodeId == null) {
            return failure(toolName, "需要提供关键词或已选结果")
        }
        keyword?.let { validateKeyword(it) }?.let { return failure(toolName, it) }
        cardNodeId?.let { validateNodeId(it) }?.let { return failure(toolName, it) }
        val episode = arguments.intOrNull("episode") ?: 1
        if (episode !in 1..DeviceLimits.MAX_EPISODE_INDEX) {
            return failure(toolName, "剧集序号必须在 1..${DeviceLimits.MAX_EPISODE_INDEX} 之间")
        }
        val runner = context.playback ?: return failure(toolName, "播放服务未初始化")
        val request = PlaybackRequest(
            keyword = keyword,
            cardNodeId = cardNodeId,
            episode = episode,
            fullscreen = arguments.booleanOrDefault("fullscreen", true),
        )
        // 换源复用同一起播编排，触发其黑屏/VIP 换源逻辑；当前来源仍可用时不保证切换。
        val result = runner.play(request, context.isActive)
        if (!result.success) {
            val detail = listOfNotNull(result.error, result.suggestion)
                .distinct()
                .joinToString(" ")
                .ifBlank { "播放失败" }
            return AgentToolResult(
                toolName = toolName,
                success = false,
                summary = redact(detail),
                mediaState = result.mediaState,
                playback = result,
            )
        }
        val summary = if (switchSource) {
            "已重新起播并尝试换源：" + playbackSummary(result, result.title, result.episode)
        } else {
            playbackSummary(result, result.title, result.episode)
        }
        return AgentToolResult(
            toolName = toolName,
            success = true,
            summary = redact(summary),
            mediaState = result.mediaState,
            playback = result,
        )
    }
}
