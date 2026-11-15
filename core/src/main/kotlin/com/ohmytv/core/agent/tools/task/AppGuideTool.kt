package com.ohmytv.core.agent.tools.task

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.apps.TvAppPlugin
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObject

/**
 * 按需加载当前前台应用的操作知识（两级渐进式披露的正文级）。
 *
 * 提示词只常驻插件名称与描述，正文由模型在需要时通过本工具加载；
 * 多插件时按前台包名选择归属插件，避免把影视仓知识用于其他应用。
 */
internal class AppGuideTool(
    private val plugins: List<TvAppPlugin>,
    private val device: DeviceGateway? = null,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        if (plugins.isEmpty()) {
            return AgentToolResult(
                toolName = NAME,
                success = false,
                summary = "当前没有已激活的应用插件，只能使用通用界面操作。",
            )
        }
        val foreground = runCatching { device?.foregroundPackage() }.getOrNull()
            ?: observation.packageName
        val plugin = plugins.firstOrNull { foreground != null && foreground in it.packageCandidates }
        if (plugin == null) {
            val names = plugins.joinToString("、") { it.displayName }
            return AgentToolResult(
                toolName = NAME,
                success = true,
                summary = "当前前台应用 ${foreground ?: "未知"} 不在已支持的应用内（已支持：$names），" +
                    "没有专属操作指南；按通用界面观测与动作操作即可。",
            )
        }
        val guide = plugin.guide
            ?: return AgentToolResult(
                toolName = NAME,
                success = true,
                summary = "${plugin.displayName} 没有专属操作指南，按通用界面观测与动作操作即可。",
            )
        return AgentToolResult(
            toolName = NAME,
            success = true,
            summary = guide,
        )
    }

    companion object {
        const val NAME = "app_guide"

        val SPEC: LlmTool = agentToolSpec(
            NAME,
            "加载当前前台应用的专属操作指南；需要应用专属知识时调用。",
        ) { }
    }
}
