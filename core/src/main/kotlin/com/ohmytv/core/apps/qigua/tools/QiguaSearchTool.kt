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
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObject

/**
 * 打开银河奇异果搜索页，按拼音首字母逐字母点击自绘键盘，再点选联想词。
 *
 * 搜索页的字母键是可点击节点，但 `set_text` 与 `input text` 都无效；
 * 逐字母 `tap` 比方向键定位更稳，因此把「字母 → 节点」的查找固化在工具里。
 */
internal class QiguaSearchTool(
    private val device: DeviceGateway,
    private val targetPackageName: String,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val keyword = arguments.stringOrNull("keyword")
        keyword?.let { validateKeyword(it) }?.let { return failure(NAME, it) }
        val initials = arguments.stringOrNull("initials")?.trim()?.lowercase()
        if (!initials.isNullOrEmpty()) {
            val invalid = initials.firstOrNull { it !in LETTERS }
            if (invalid != null) {
                return failure(NAME, "不支持的字符「$invalid」，拼音首字母只接受 a-z 与 0-9")
            }
            if (initials.length > MAX_INITIALS) {
                return failure(NAME, "拼音首字母不能超过 $MAX_INITIALS 个字符")
            }
        }

        var current = observation
        if (current.packageName != targetPackageName) {
            val launch = device.launchApp(targetPackageName)
            if (!launch.success) {
                return failure(NAME, launch.error ?: "启动银河奇异果失败")
            }
            current = awaitReady()
        }

        // 启动营销浮层会盖住整个界面，此时 dump 只剩关闭提示。
        if (current.findLabel(PROMO_CLOSE_LABEL) != null) {
            device.pressKey(Key.BACK)
            current = device.observe()
        }
        if (!current.isSearchPage() && current.findLabel(SEARCH_LABEL)?.focused != true) {
            val entered = openSearchPage(current)
            if (entered != null) {
                return failure(NAME, entered)
            }
            current = device.observe()
        }

        if (!initials.isNullOrEmpty()) {
            val typed = typeInitials(initials)
            if (typed != null) {
                return failure(NAME, typed)
            }
            current = device.observe()
        }

        val guesses = current.guessTitles()
        if (!keyword.isNullOrEmpty()) {
            val match = guesses.firstOrNull { (_, text) -> text == keyword }
                ?: guesses.firstOrNull { (_, text) -> text.contains(keyword) }
            if (match != null) {
                val node = match.first
                val tapped = device.tap(
                    nodeId = node.nodeId,
                    expectedText = node.text,
                    expectedResourceId = node.resourceId,
                    expectedBounds = node.bounds,
                    expectedObservation = current,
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

        val candidates = guesses.map { it.second }.distinct().take(MAX_GUESSES)
        val summary = buildString {
            append("已打开银河奇异果搜索页")
            if (!initials.isNullOrEmpty()) {
                append("并输入「${redact(initials)}」")
            }
            if (candidates.isEmpty()) {
                append("；当前没有联想词，可用 DPAD 逐字母输入拼音，set_text 与 input text 均无效")
            } else {
                append("；可点选联想词：")
                append(candidates.joinToString("、") { redact(it) })
            }
            if (!keyword.isNullOrEmpty() && candidates.isNotEmpty()) {
                append("；未找到「${redact(keyword)}」的联想词")
            }
        }
        return actionResult(NAME, true, summary)
    }

    /**
     * 冷启动后界面需要一段时间才可读（模拟器上 arm64 翻译更慢），
     * 这里逐次观测并关掉营销浮层，避免拿半加载的界面判定“没有搜索入口”。
     */
    private suspend fun awaitReady(): Observation {
        var current = device.observe()
        repeat(READY_ATTEMPTS) { attempt ->
            if (current.packageName == targetPackageName &&
                (current.findLabel(SEARCH_LABEL) != null || current.isSearchPage())
            ) {
                return current
            }
            if (current.findLabel(PROMO_CLOSE_LABEL) != null) {
                device.pressKey(Key.BACK)
            }
            if (attempt < READY_ATTEMPTS - 1) {
                device.waitFor(READY_DELAY_MS)
                current = device.observe()
            }
        }
        return current
    }

    /** 搜索页已显示输入框或全键盘时不需要再导航。 */
    private fun Observation.isSearchPage(): Boolean =
        searchInputText() != null || letterKey('a') != null

    /** 首页焦点默认在「首页」，向上逐级确认，避免连按误入会员中心。 */
    private suspend fun openSearchPage(initial: Observation): String? {
        var current = initial
        var entry = current.findLabel(SEARCH_LABEL)
        if (entry == null) {
            for (ignored in 0 until MAX_MENU_UP) {
                if (current.findLabel(SEARCH_LABEL)?.focused == true) break
                val pressed = device.pressKey(Key.DPAD_UP)
                if (!pressed.success) {
                    return pressed.error ?: "方向键未生效"
                }
                current = device.observe()
            }
            entry = current.findLabel(SEARCH_LABEL)
        }
        if (entry == null) {
            return "没有找到银河奇异果的搜索入口"
        }
        if (entry.focused) {
            val pressed = device.pressKey(Key.DPAD_CENTER)
            return if (pressed.success) null else (pressed.error ?: "确认键未生效")
        }
        val tapped = device.tap(
            nodeId = entry.nodeId,
            expectedText = entry.text,
            expectedResourceId = entry.resourceId,
            expectedBounds = entry.bounds,
            expectedObservation = current,
        )
        return if (tapped.success) null else (tapped.error ?: "点击搜索入口失败")
    }

    /** 输入前先清空，避免与上一次的残留拼音拼接。 */
    private suspend fun typeInitials(initials: String): String? {
        var current = device.observe()
        val input = current.searchInputText()
        if (!input.isNullOrBlank() && input != INPUT_HINT) {
            val clear = current.clickableContainerOf(CLEAR_LABEL)
                ?: return "搜索框已有内容「${redact(input)}」，但找不到清空按钮，请先手动清空"
            val cleared = tapNode(clear, current)
            if (cleared != null) {
                return cleared
            }
            current = device.observe()
        }
        for (char in initials) {
            val key = current.letterKey(char)
                ?: return "全键盘上找不到字母「$char」，请确认搜索页已显示全键盘"
            val tapped = tapNode(key, current)
            if (tapped != null) {
                return tapped
            }
            current = device.observe()
        }
        return null
    }

    private suspend fun tapNode(node: UiNode, observation: Observation): String? {
        val tapped = device.tap(
            nodeId = node.nodeId,
            expectedText = node.text,
            expectedResourceId = node.resourceId,
            expectedBounds = node.bounds,
            expectedObservation = observation,
        )
        return if (tapped.success) null else (tapped.error ?: "点击「${node.label()}」失败")
    }

    companion object {
        const val NAME = "qigua_search"
        private const val SEARCH_LABEL = "搜索"
        private const val CLEAR_LABEL = "清空"
        private const val MAX_MENU_UP = 4
        private const val MAX_GUESSES = 6
        private const val MAX_INITIALS = 8
        private const val READY_ATTEMPTS = 5
        private const val READY_DELAY_MS = 800L
        private val LETTERS = ('a'..'z') + ('0'..'9')

        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "打开银河奇异果搜索页；传 initials 时逐字母点击自绘键盘输入拼音，" +
                "再按 keyword 点选联想词或结果卡片。set_text 与 input text 无效。",
        ) {
            putString("keyword", "可选片名；命中联想词时直接点选")
            putString("initials", "可选拼音首字母（如 qyn），只接受 a-z 与 0-9")
        }
    }
}
