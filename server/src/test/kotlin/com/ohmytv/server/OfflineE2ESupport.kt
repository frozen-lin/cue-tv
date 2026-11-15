package com.ohmytv.server

import com.ohmytv.core.device.DeviceCapabilities
import com.ohmytv.core.device.DeviceChannel
import com.ohmytv.core.device.DeviceStatus
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.Screenshot
import com.ohmytv.core.device.ScreenSize
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.LlmMessage
import com.ohmytv.core.llm.LlmRequest
import com.ohmytv.core.llm.LlmResponse
import com.ohmytv.core.llm.LlmToolCall
import com.ohmytv.core.playback.PlaybackConfig
import com.ohmytv.core.search.SearchCard
import com.ohmytv.testkit.DeviceAction
import com.ohmytv.testkit.DeviceScript
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.server.testing.ApplicationTestBuilder
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 离线 E2E 统一使用的任务文本，与规格中的 MVP 场景一致。 */
internal const val E2E_TASK_TEXT: String = "打开影视仓搜索庆余年并播放"

/** 二十次连续任务覆盖的来源场景。 */
internal enum class SourceScenario(
    val label: String,
    val expectedSuccess: Boolean,
) {
    NORMAL("正常源直接起播", true),
    BLACK_SCREEN("首源黑屏后自动换源", true),
    VIP_BLOCKED("首源 VIP 后跳过换源", true),
    NO_USABLE_SOURCE("所有来源不可用", false),
}

/** 单次任务的离线 E2E 记录，只包含 WebSocket 和假设备动作可观察到的数据。 */
internal data class E2ERunRecord(
    val index: Int,
    val scenario: SourceScenario,
    val success: Boolean,
    val agentSteps: Int,
    val deviceActions: Int,
    val simulatedMillis: Long,
    val summary: String?,
    val failureReason: String?,
)

/**
 * 按任务返回固定工具调用的假 LLM：第一步起播，第二步结束任务。
 *
 * 失败场景由 [beginTask] 指定，第二步返回 `finish(success=false)`，
 * 这样服务端会返回结构化错误，测试无需读取 Agent 内部状态。
 */
internal class ScenarioLlm : LlmClient {
    private var calls = 0
    private var expectedSuccess = true

    @Synchronized
    fun beginTask(expectedSuccess: Boolean) {
        this.expectedSuccess = expectedSuccess
        calls = 0
    }

    override suspend fun complete(request: LlmRequest): LlmResponse {
        calls += 1
        return if (calls == 1) playResponse() else finishResponse(expectedSuccess)
    }

    private fun playResponse(): LlmResponse = LlmResponse(
        message = LlmMessage(
            role = "assistant",
            content = "执行 play",
            toolCalls = listOf(
                LlmToolCall(
                    id = "call-play",
                    name = "play",
                    argumentsJson = """{"keyword":"庆余年","episode":1,"fullscreen":false}""",
                ),
            ),
        ),
        finishReason = "tool_calls",
    )

    private fun finishResponse(success: Boolean): LlmResponse {
        val summary = if (success) "已开始播放《庆余年》第 1 集" else "没有可用来源"
        return LlmResponse(
            message = LlmMessage(
                role = "assistant",
                content = "执行 finish",
                toolCalls = listOf(
                    LlmToolCall(
                        id = "call-finish",
                        name = "finish",
                        argumentsJson = """{"success":$success,"summary":"$summary"}""",
                    ),
                ),
            ),
            finishReason = "tool_calls",
        )
    }
}

/** 离线 E2E 的固定设备状态、脚本和配置。 */
internal object E2EFixtures {

    val deviceStatus: DeviceStatus = DeviceStatus(
        channel = DeviceChannel.SHIZUKU,
        available = true,
        capabilities = DeviceCapabilities(
            observe = true,
            tap = true,
            setText = true,
            pressKey = true,
            launchApp = true,
            screenshot = true,
            mediaState = true,
            dumpUi = true,
            swipe = true,
        ),
        message = "离线 E2E 假设备通道",
        screenSize = ScreenSize(1920, 1080),
    )

    fun playbackConfig(): PlaybackConfig = PlaybackConfig(
        detailTimeoutMs = 2_000L,
        verifyTimeoutMs = 2_000L,
        pollIntervalMs = 400L,
        fullscreenTimeoutMs = 1_000L,
        overallTimeoutMs = 30_000L,
        maxSources = 3,
        sourceAttemptTimeoutMs = 3_000L,
        fallbackOverallTimeoutMs = 30_000L,
        sourceFallbackEnabled = true,
    )

    fun agentConfig(): TvAgentConfig = TvAgentConfig(
        authTimeoutMillis = 1_000L,
        targetPackageName = "com.huawei.himovceie",
        agentPlannerEnabled = false,
        agentNotetakerEnabled = false,
        agentMaxSteps = 10,
        agentTimeoutMillis = 60_000L,
        agentLlmTimeoutMillis = 5_000L,
        agentConfirmationTimeoutMillis = 500L,
        cacheEnabled = false,
    )

    fun scriptFor(scenario: SourceScenario): DeviceScript = when (scenario) {
        SourceScenario.NORMAL -> normalScript()
        SourceScenario.BLACK_SCREEN -> blackScreenScript()
        SourceScenario.VIP_BLOCKED -> vipBlockedScript()
        SourceScenario.NO_USABLE_SOURCE -> noUsableSourceScript()
    }

    /** 正常源：搜索页 -> 详情页 -> 播放器出现 -> 媒体状态确认播放。 */
    private fun normalScript(): DeviceScript {
        val search = searchObservation("玩偶哥哥┃4K弹幕")
        val detail = PlaybackServerFixtures.detailObservation(
            source = "来源：玩偶哥哥┃4K弹幕",
        )
        val player = PlaybackServerFixtures.detailObservation(
            source = "来源：玩偶哥哥┃4K弹幕",
            playerVisible = true,
        )
        return DeviceScript(
            observations = listOf(search, search, detail, player, player, player),
            mediaStates = listOf(
                MediaState(playbackState = PlaybackState.UNKNOWN),
                MediaState(playbackState = PlaybackState.UNKNOWN),
                MediaState(playbackState = PlaybackState.PLAYING, positionMs = 2_000L),
                MediaState(playbackState = PlaybackState.PLAYING, positionMs = 4_000L),
            ),
        )
    }

    /** 首源黑屏：两次黑屏信号后换源，第二源媒体状态为播放中。 */
    private fun blackScreenScript(): DeviceScript {
        val search = searchObservation("热播┃多线")
        val blockedDetail = PlaybackServerFixtures.detailObservation(
            source = "来源：热播┃多线",
            quickSearch = true,
        )
        val blockedPlayer = PlaybackServerFixtures.detailObservation(
            source = "来源：热播┃多线",
            quickSearch = true,
            playerVisible = true,
        )
        val goodDetail = PlaybackServerFixtures.detailObservation(
            source = "来源：玩偶哥哥┃4K弹幕",
            quickSearch = true,
        )
        val goodPlayer = PlaybackServerFixtures.detailObservation(
            source = "来源：玩偶哥哥┃4K弹幕",
            quickSearch = true,
            playerVisible = true,
        )
        return DeviceScript(
            observations = listOf(
                search,
                search,
                blockedDetail,
                blockedPlayer,
                blockedPlayer,
                blockedDetail,
                PlaybackServerFixtures.quickSearchObservation(
                    listOf("热播┃多线", "玩偶哥哥┃4K弹幕"),
                ),
                goodDetail,
                goodPlayer,
                goodPlayer,
            ),
            screenshots = listOf(Screenshot(bytes = byteArrayOf(1, 2, 3), isBlack = true)),
            mediaStates = listOf(
                MediaState(playbackState = PlaybackState.IDLE),
                MediaState(playbackState = PlaybackState.IDLE),
                MediaState(playbackState = PlaybackState.IDLE),
                MediaState(playbackState = PlaybackState.PLAYING, positionMs = 1_000L),
                MediaState(playbackState = PlaybackState.PLAYING, positionMs = 3_000L),
            ),
        )
    }

    /** 首源 VIP：不点击付费入口，直接从快速搜索选择下一个来源。 */
    private fun vipBlockedScript(): DeviceScript {
        val search = searchObservation("热播┃多线")
        val blockedDetail = PlaybackServerFixtures.detailObservation(
            source = "来源：VIP会员专线",
            quickSearch = true,
        )
        val goodDetail = PlaybackServerFixtures.detailObservation(
            source = "来源：玩偶哥哥┃4K弹幕",
            quickSearch = true,
        )
        val goodPlayer = PlaybackServerFixtures.detailObservation(
            source = "来源：玩偶哥哥┃4K弹幕",
            quickSearch = true,
            playerVisible = true,
        )
        return DeviceScript(
            observations = listOf(
                search,
                search,
                blockedDetail,
                PlaybackServerFixtures.quickSearchObservation(
                    listOf("VIP会员专线", "玩偶哥哥┃4K弹幕"),
                ),
                goodDetail,
                goodPlayer,
                goodPlayer,
            ),
            mediaStates = listOf(
                MediaState(playbackState = PlaybackState.UNKNOWN),
                MediaState(playbackState = PlaybackState.PLAYING, positionMs = 1_000L),
                MediaState(playbackState = PlaybackState.PLAYING, positionMs = 2_000L),
            ),
        )
    }

    /** 所有来源不可用：首源 VIP，快速搜索为空。 */
    private fun noUsableSourceScript(): DeviceScript {
        val search = searchObservation("热播┃多线")
        val blockedDetail = PlaybackServerFixtures.detailObservation(
            source = "来源：VIP会员专线",
            quickSearch = true,
        )
        return DeviceScript(
            observations = listOf(
                search,
                search,
                blockedDetail,
                PlaybackServerFixtures.quickSearchEmptyObservation(),
                PlaybackServerFixtures.quickSearchEmptyObservation(),
            ),
            mediaStates = listOf(
                MediaState(playbackState = PlaybackState.UNKNOWN),
                MediaState(playbackState = PlaybackState.UNKNOWN),
            ),
        )
    }

    private fun searchObservation(source: String) =
        PlaybackServerFixtures.searchObservation(
            listOf(SearchCard("庆余年", source, "全36集", "0.2.0")),
        )
}

/** 打开一个已认证的离线 E2E WebSocket 会话。 */
internal suspend fun ApplicationTestBuilder.openE2ESession(
    controller: TvAgentController,
): DefaultClientWebSocketSession {
    val cookie = pairingClient().pairAndGetCookie(controller)
    val ws = websocketClient().openSession(cookie)
    check(ws.receiveMessage() is com.ohmytv.protocol.ServerMessage.State) {
        "认证后应先收到 connected 状态"
    }
    return ws
}

/** 读取 Agent 任务消息，直到 `task_done` 或 `error`。 */
internal suspend fun DefaultClientWebSocketSession.receiveAgentFlow(
    onConfirm: suspend (com.ohmytv.protocol.ServerMessage.ConfirmRequest) -> Unit = {},
): List<com.ohmytv.protocol.ServerMessage> = kotlinx.coroutines.withTimeout(10_000) {
    val messages = mutableListOf<com.ohmytv.protocol.ServerMessage>()
    var done = false
    while (!done) {
        val message = receiveMessage()
        messages += message
        when (message) {
            is com.ohmytv.protocol.ServerMessage.ConfirmRequest -> onConfirm(message)
            is com.ohmytv.protocol.ServerMessage.TaskDone -> done = true
            is com.ohmytv.protocol.ServerMessage.Error -> done = true
            else -> Unit
        }
    }
    messages
}

/** 从设备动作序列中取出与来源切换相关的点击路径。 */
internal fun sourceSwitchTaps(actions: List<DeviceAction>): List<String?> {
    val taps = actions.filterIsInstance<DeviceAction.Tap>()
    val quickSearchIndex = taps.indexOfFirst { it.nodeId == "0.10" }
    if (quickSearchIndex < 0) {
        return emptyList()
    }
    return taps.drop(quickSearchIndex + 1).map { it.nodeId }
}

/** 渲染 Markdown 汇总，并同时写入模块构建目录。 */
internal fun writeOfflineReport(records: List<E2ERunRecord>): File {
    val directory = File("build/reports/offline-e2e").apply { mkdirs() }
    val file = directory.resolve("E2E-OFFLINE-REPORT.md")
    file.writeText(renderOfflineReport(records), Charsets.UTF_8)
    return file
}

internal fun renderOfflineReport(records: List<E2ERunRecord>): String {
    val successCount = records.count { it.success }
    val rate = if (records.isEmpty()) 0.0 else successCount * 100.0 / records.size
    val averageMillis = if (records.isEmpty()) 0 else records.sumOf { it.simulatedMillis } / records.size
    val generatedAt = LocalDateTime.now()
        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
    return buildString {
        appendLine("# 离线 E2E 报告（JVM）")
        appendLine()
        appendLine("- 生成时间：$generatedAt")
        appendLine("- 任务文本：$E2E_TASK_TEXT")
        appendLine("- 运行次数：${records.size}")
        appendLine("- 成功次数：$successCount")
        appendLine("- 成功率：${"%.1f".format(rate)}%")
        appendLine("- 平均模拟耗时：${averageMillis}ms")
        appendLine("- 说明：本报告只使用 Ktor test host、真实 WebSocket、假设备和假 LLM；未连接任何电视。")
        appendLine()
        appendLine("| # | 场景 | 结果 | Agent 步骤 | 设备动作 | 模拟耗时(ms) | 摘要/失败原因 |")
        appendLine("| --- | --- | --- | --- | --- | --- | --- |")
        records.forEach { record ->
            val result = if (record.success) "成功" else "失败"
            val detail = record.failureReason ?: record.summary.orEmpty()
            appendLine(
                "| ${record.index} | ${record.scenario.label} | $result | " +
                    "${record.agentSteps} | ${record.deviceActions} | " +
                    "${record.simulatedMillis} | ${detail.replace("|", "\\|")} |",
            )
        }
        appendLine()
        appendLine("## 场景统计")
        appendLine()
        SourceScenario.entries.forEach { scenario ->
            val runs = records.filter { it.scenario == scenario }
            if (runs.isNotEmpty()) {
                val passed = runs.count { it.success }
                appendLine("- ${scenario.label}：$passed/${runs.size} 成功")
            }
        }
    }
}
