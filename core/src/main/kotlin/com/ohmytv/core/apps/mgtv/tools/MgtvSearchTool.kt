package com.ohmytv.core.apps.mgtv.tools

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

/** 打开芒果TV搜索页，可按字母序列输入拼音，或点选已有联想词/历史词。 */
internal class MgtvSearchTool(
    private val device: DeviceGateway,
    private val targetPackageName: String,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val keyword = arguments.stringOrNull("keyword")
        keyword?.let { validateKeyword(it) }?.let { return failure(NAME, it) }
        val letters = arguments.stringOrNull("letters")?.uppercase()
        if (letters != null) {
            if (!LETTER_PATTERN.matches(letters) || letters.length > MAX_LETTERS) {
                return failure(NAME, "字母序列只能包含 A-Z 与 0-9，且不超过 $MAX_LETTERS 位")
            }
        }

        var current = observation
        if (current.packageName != targetPackageName) {
            val launch = device.launchApp(targetPackageName)
            if (!launch.success) {
                return failure(NAME, launch.error ?: "启动芒果TV失败")
            }
            current = device.observe()
        }

        var entry = current.findLabel(SEARCH_LABEL)
        if (entry == null) {
            // 首页焦点在「首页」；向上会经过 VIP 项，逐步观测后再按键。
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

        if (!letters.isNullOrEmpty()) {
            for (letter in letters) {
                val key = current.findKey(letter.toString())
                    ?: return failure(NAME, "当前搜索页没有字母键 $letter")
                val typed = device.tap(
                    nodeId = key.nodeId,
                    expectedText = key.text,
                    expectedResourceId = key.resourceId,
                    expectedBounds = key.bounds,
                )
                if (!typed.success) {
                    return failure(NAME, typed.error ?: "输入字母 $letter 失败")
                }
                val next = device.observe()
                if (next.error == null && next.nodes.isNotEmpty()) current = next
            }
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
                        summary = "已在芒果TV中选择「${redact(match.second)}」",
                    )
                } else {
                    failure(NAME, tapped.error ?: "选择联想词失败")
                }
            }
        }

        val titles = current.selectableTitles()
            .map { it.second }
            .distinct()
            .take(MAX_TITLES)
        val summary = buildString {
            append("已打开芒果TV搜索页")
            if (!letters.isNullOrEmpty()) append("，已输入 $letters")
            if (titles.isEmpty()) {
                append("；点击字母键输入拼音，input text 与 set_text 均无效")
            } else {
                append("；当前可点选：")
                append(titles.joinToString("、") { redact(it) })
            }
            if (!keyword.isNullOrEmpty()) {
                append("；未找到「${redact(keyword)}」，请改用 letters 输入拼音")
            }
        }
        return actionResult(NAME, true, summary)
    }

    companion object {
        const val NAME = "mgtv_search"
        private const val SEARCH_LABEL = "搜索"
        private const val MAX_MENU_UP = 4
        private const val MAX_LETTERS = 20
        private const val MAX_TITLES = 5
        private val LETTER_PATTERN = Regex("[A-Z0-9]+")
        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "打开芒果TV搜索页。letters 可逐字母输入拼音，keyword 命中联想词/历史词时直接点选。",
        ) {
            putString("letters", "可选拼音首字母或全拼，仅 A-Z 与 0-9")
            putString("keyword", "可选片名；命中联想词时直接点选")
        }
    }
}
