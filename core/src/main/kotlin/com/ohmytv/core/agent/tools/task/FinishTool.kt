package com.ohmytv.core.agent.tools.task

import com.ohmytv.core.agent.AgentTerminal
import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.LaunchTracker
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.booleanOrDefault
import com.ohmytv.core.agent.tools.intOrNull
import com.ohmytv.core.agent.tools.playbackSummary
import com.ohmytv.core.agent.tools.putBoolean
import com.ohmytv.core.agent.tools.putInteger
import com.ohmytv.core.agent.tools.putString
import com.ohmytv.core.agent.tools.redact
import com.ohmytv.core.agent.tools.redactNullable
import com.ohmytv.core.agent.tools.stringOrNull
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import com.ohmytv.core.playback.PlaybackResult
import kotlinx.serialization.json.JsonObject

/**
 * 任务完成；未提供片名/剧集时用最近一次起播结果补全。
 *
 * 当任务最后一步是启动应用时，先用前台包名核对结果：
 * 前台不是目标应用就不允许宣告成功，避免模型自述完成而实际没切换。
 */
internal class FinishTool(
    private val lastPlayback: () -> PlaybackResult?,
    private val device: DeviceGateway? = null,
    private val launches: LaunchTracker? = null,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val success = arguments.booleanOrDefault("success", true)
        val launched = launches?.lastPackage()
        val gateway = device
        if (success && launched != null && gateway != null) {
            val foreground = runCatching { gateway.foregroundPackage() }.getOrNull()
            if (foreground != null && foreground != launched) {
                val message = "启动 $launched 后前台实际是 $foreground，任务未达成"
                return AgentToolResult(
                    toolName = NAME,
                    success = false,
                    summary = redact(message),
                    terminal = AgentTerminal.Finish(
                        success = false,
                        summary = redact(message),
                        title = null,
                        source = null,
                        episode = null,
                        mediaState = null,
                    ),
                )
            }
        }
        val playback = lastPlayback()
        val title = arguments.stringOrNull("title") ?: playback?.title
        val source = arguments.stringOrNull("source") ?: playback?.source
        val episode = arguments.intOrNull("episode") ?: playback?.episode
        val summary = arguments.stringOrNull("summary")
            ?: if (playback?.success == true) {
                playbackSummary(playback, title, episode)
            } else if (success) {
                "任务完成"
            } else {
                "任务未完成"
            }
        return AgentToolResult(
            toolName = NAME,
            success = success,
            summary = redact(summary),
            mediaState = playback?.mediaState,
            terminal = AgentTerminal.Finish(
                success = success,
                summary = redact(summary),
                title = redactNullable(title),
                source = redactNullable(source),
                episode = episode,
                mediaState = playback?.mediaState,
            ),
        )
    }

    companion object {
        const val NAME = "finish"

        val SPEC: LlmTool = agentToolSpec(NAME, "任务完成。") {
            putBoolean("success", "是否成功")
            putString("summary", "完成摘要")
            putString("title", "片名")
            putString("source", "来源")
            putInteger("episode", "剧集序号")
        }
    }
}
