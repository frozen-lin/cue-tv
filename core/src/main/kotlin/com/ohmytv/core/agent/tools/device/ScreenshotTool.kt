package com.ohmytv.core.agent.tools.device

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.putString
import com.ohmytv.core.agent.tools.redact
import com.ohmytv.core.agent.tools.stringOrNull
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import com.ohmytv.core.vision.VisionClient
import com.ohmytv.protocol.DeviceLimits
import kotlinx.serialization.json.JsonObject

/** 截图并返回黑屏判定；配置视觉模型时附带描述。 */
internal class ScreenshotTool(
    private val device: DeviceGateway,
    private val vision: VisionClient?,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val reason = arguments.stringOrNull("reason")?.take(DeviceLimits.MAX_REASON_LENGTH)
            ?: "Agent 截图"
        val shot = device.screenshot(reason)
        if (shot.error != null) {
            return AgentToolResult(
                toolName = NAME,
                success = false,
                summary = redact("截图失败：${shot.error}"),
            )
        }
        val client = vision
        if (client == null) {
            val summary = if (shot.isBlack) {
                "截图完成，画面可能黑屏；视觉模型未配置"
            } else {
                "截图完成；视觉模型未配置"
            }
            return AgentToolResult(NAME, success = true, summary = redact(summary))
        }
        val description = runCatching { client.describe(shot, reason) }.getOrNull()
        val summary = when {
            description == null -> "截图完成，但视觉描述失败"
            !description.available -> description.error ?: "视觉模型未配置"
            else -> buildString {
                append("截图完成")
                if (shot.isBlack) append("，画面可能黑屏")
                append("；视觉描述：")
                append(description.description ?: "无")
                if (description.suggestions.isNotEmpty()) {
                    append("；建议：")
                    append(description.suggestions.joinToString("、"))
                }
            }
        }
        return AgentToolResult(NAME, success = true, summary = redact(summary))
    }

    companion object {
        const val NAME = "screenshot"

        val SPEC: LlmTool = agentToolSpec(NAME, "截图并返回是否黑屏；不返回图片内容。") {
            putString("reason", "截图原因")
        }
    }
}
