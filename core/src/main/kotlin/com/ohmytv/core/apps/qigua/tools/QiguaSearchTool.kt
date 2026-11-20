package com.ohmytv.core.apps.qigua.tools

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.actionResult
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.failure
import com.ohmytv.core.agent.tools.putString
import com.ohmytv.core.agent.tools.redact
import com.ohmytv.core.agent.tools.stringOrNull
import com.ohmytv.core.agent.tools.validateKeyword
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObject

/** 打开银河奇异果搜索页；关键词命中联想词时直接点选。 */
internal class QiguaSearchTool(
    private val device: DeviceGateway,
    private val targetPackageName: String,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val keyword = arguments.stringOrNull("keyword")
        keyword?.let { validateKeyword(it) }?.let { return failure(NAME, it) }

        var current = observation
        if (current.packageName != targetPackageName) {
            val launch = device.launchApp(targetPackageName)
            if (!launch.success) {
                return failure(NAME, launch.error ?: "启动银河奇异果失败")
            }
            current = device.observe()
        }

        var entry = current.findLabel(SEARCH_LABEL)
        if (entry == null) {
            // 首页焦点默认落在「首页」，向上逐级确认，避免连按误入会员中心。
            for (ignored in 0 until MAX_MENU_UP) {
                if (current.findLabel(SEARCH_LABEL)?.focused == true) break
                device.pressKey(Key.DPAD_UP)
                current = device.observe()
            }
            entry = current.findLabel(SEARCH_LABEL)
        }
        if (entry != null) {
            val tapped = device.tap(
                nodeId = entry.nodeId,
                expectedText = entry.text,
                expectedResourceId = entry.resourceId,
                expectedBounds = entry.bounds,
            )
            if (!tapped.success) {
                return failure(NAME, tapped.error ?: "点击搜索入口失败")
            }
            current = device.observe()
        }

        if (!keyword.isNullOrEmpty()) {
            val match = current.selectableTitles().firstOrNull { (_, text) -> text == keyword }
                ?: current.selectableTitles().firstOrNull { (_, text) -> text.contains(keyword) }
            if (match != null) {
                val node = match.first
                val tapped = device.tap(
                    nodeId = node.nodeId,
                    expectedText = node.text,
                    expectedResourceId = node.resourceId,
                    expectedBounds = node.bounds,
                )
                return if (tapped.success) {
                    AgentToolResult(
                        toolName = NAME,
                        success = true,
                        summary = "已在银河奇异果中选择「${redact(match.second)}」",
                    )
                } else {
                    failure(NAME, tapped.error ?: "选择联想词失败")
                }
            }
        }

        val guesses = current.selectableTitles()
            .map { it.second }
            .distinct()
            .take(MAX_GUESSES)
        val summary = buildString {
            append("已打开银河奇异果搜索页")
            if (guesses.isEmpty()) {
                append("；用 DPAD 在全键盘上逐字母输入拼音，set_text 与 input text 均无效")
            } else {
                append("；当前可点选：")
                append(guesses.joinToString("、") { redact(it) })
            }
            if (!keyword.isNullOrEmpty()) {
                append("；未找到「${redact(keyword)}」的联想词，请手动输入拼音")
            }
        }
        return actionResult(NAME, true, summary)
    }

    companion object {
        const val NAME = "qigua_search"
        private const val SEARCH_LABEL = "搜索"
        private const val MAX_MENU_UP = 4
        private const val MAX_GUESSES = 5
        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "打开银河奇异果搜索页。关键词命中联想词或搜索历史时直接点选，" +
                "否则停留在搜索页等待遥控器逐字母输入拼音。",
        ) {
            putString("keyword", "可选片名；命中联想词时直接点选")
        }
    }
}
