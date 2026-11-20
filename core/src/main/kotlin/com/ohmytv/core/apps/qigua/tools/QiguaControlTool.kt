package com.ohmytv.core.apps.qigua.tools

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.failure
import com.ohmytv.core.agent.tools.putEnum
import com.ohmytv.core.agent.tools.stringOrNull
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import com.ohmytv.protocol.PlaybackActionNames
import kotlinx.serialization.json.JsonObject

/** 银河奇异果播放控制：媒体键与音量。 */
internal class QiguaControlTool(
    private val device: DeviceGateway,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val action = arguments.stringOrNull("action")
            ?: return failure(NAME, "缺少播放控制动作")
        val key = when (action) {
            PlaybackActionNames.PLAY_PAUSE -> Key.MEDIA_PLAY_PAUSE
            PlaybackActionNames.VOLUME_UP -> Key.VOLUME_UP
            PlaybackActionNames.VOLUME_DOWN -> Key.VOLUME_DOWN
            PlaybackActionNames.FAST_FORWARD -> Key.MEDIA_FAST_FORWARD
            PlaybackActionNames.BACK -> Key.BACK
            else -> return failure(NAME, "不支持的播放控制动作：$action")
        }
        val result = device.pressKey(key)
        if (!result.success) {
            return failure(NAME, result.error ?: "播放控制失败")
        }
        val media = runCatching { device.mediaState() }.getOrNull()
        return AgentToolResult(
            toolName = NAME,
            success = true,
            summary = "已执行银河奇异果播放控制：$action",
            mediaState = media,
        )
    }

    companion object {
        const val NAME = "qigua_control"
        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "银河奇异果播放控制：播放/暂停、音量、快进、返回。",
            required = listOf("action"),
        ) {
            putEnum("action", PlaybackActionNames.ALL.toList())
        }
    }
}
