package com.ohmytv.core.apps.ktcp.tools

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.actionResult
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.failure
import com.ohmytv.core.agent.tools.putString
import com.ohmytv.core.agent.tools.redact
import com.ohmytv.core.agent.tools.stringOrNull
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObject

/**
 * 在云视听极光搜索页输入拼音首字母。
 *
 * 界面全自绘，`set_text` 与 `input text` 都无效，只能靠方向键在 6×6 键盘上定位后确认；
 * 本工具把「字母 → 方向键序列」的换算固化下来，避免模型逐键试错。
 */
internal class KtcpSearchTool(
    private val device: DeviceGateway,
    private val targetPackageName: String,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val raw = arguments.stringOrNull("initials")?.trim()?.lowercase()
            ?: return failure(NAME, "缺少拼音首字母")
        if (raw.isEmpty()) {
            return failure(NAME, "拼音首字母不能为空")
        }
        if (raw.length > MAX_INITIALS) {
            return failure(NAME, "拼音首字母不能超过 $MAX_INITIALS 个字符")
        }
        val targets = raw.map { char ->
            KtcpKeyboard.positionOf(char)
                ?: return failure(NAME, "不支持的字符「$char」，只接受 a-z 与 0-9")
        }
        if (observation.packageName != targetPackageName) {
            return failure(NAME, "当前不在云视听极光搜索页，请先启动应用并进入搜索页")
        }

        var current = KtcpKeyboard.ENTRY
        for (target in targets) {
            val moved = moveTo(current, target)
            if (moved != null) {
                return failure(NAME, moved)
            }
            val confirmed = device.pressKey(Key.DPAD_CENTER)
            if (!confirmed.success) {
                return failure(NAME, confirmed.error ?: "确认键未生效")
            }
            // 每次按键后重新观测，避免界面尚未刷新就继续注入。
            device.observe()
            current = target
        }

        return actionResult(
            NAME,
            true,
            "已在云视听极光搜索页输入「${redact(raw)}」；" +
                "联想词与结果不可读，请先 screenshot 确认，再按 RIGHT 移出键盘进入「猜你想搜」选择。",
        )
    }

    /** 先横向再纵向移动；真机确认竖向移动保持列不变。 */
    private suspend fun moveTo(from: KtcpKeyPosition, to: KtcpKeyPosition): String? {
        for (ignored in from.col until to.col) {
            val result = device.pressKey(Key.DPAD_RIGHT)
            if (!result.success) {
                return result.error ?: "右移失败"
            }
        }
        for (ignored in to.col until from.col) {
            val result = device.pressKey(Key.DPAD_LEFT)
            if (!result.success) {
                return result.error ?: "左移失败"
            }
        }
        for (ignored in from.row until to.row) {
            val result = device.pressKey(Key.DPAD_DOWN)
            if (!result.success) {
                return result.error ?: "下移失败"
            }
        }
        for (ignored in to.row until from.row) {
            val result = device.pressKey(Key.DPAD_UP)
            if (!result.success) {
                return result.error ?: "上移失败"
            }
        }
        return null
    }

    companion object {
        const val NAME = "ktcp_search"
        private const val MAX_INITIALS = 8

        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "在云视听极光搜索页输入拼音首字母（如「庆余年」传 qyn）。" +
                "需要已进入搜索页、输入框为空、且进入后未按过方向键（工具从默认焦点 O 开始定位）；" +
                "界面全自绘，set_text 无效。" +
                "输入完成后联想词不可读，需截图确认后按 RIGHT 选择。",
            required = listOf("initials"),
        ) {
            putString("initials", "拼音首字母，仅 a-z 与 0-9，最多 8 个字符")
        }
    }
}
