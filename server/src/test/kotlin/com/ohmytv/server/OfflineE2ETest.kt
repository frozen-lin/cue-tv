package com.ohmytv.server

import com.ohmytv.core.device.Key
import com.ohmytv.core.apps.tvbox.playback.PlaybackOrchestrator
import com.ohmytv.core.search.SearchCard
import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.ServerMessage
import com.ohmytv.testkit.DeviceAction
import com.ohmytv.testkit.FakeClock
import com.ohmytv.testkit.FakeSearchGateway
import com.ohmytv.testkit.ScriptedDeviceGateway
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.server.testing.testApplication
import io.ktor.websocket.close
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 离线端到端套件：真实 Ktor test host + 真实 WebSocket + 假设备/假搜索/假 LLM/假时钟。
 *
 * 不连接电视，不读取 Agent 内部状态；所有断言基于 WebSocket 消息和设备动作序列。
 */
class OfflineE2ETest {

    @Test
    fun `连续二十次搜索并起播任务成功率不低于百分之八十`() = testApplication {
        val clock = FakeClock()
        val device = ScriptedDeviceGateway(deviceStatus = E2EFixtures.deviceStatus)
        val search = FakeSearchGateway()
        val llm = ScenarioLlm()
        val controller = startAgent(
            clock = clock,
            deviceGateway = device,
            llmClient = llm,
            searchGateway = search,
            playbackOrchestratorPort = PlaybackOrchestrator(
                device = device,
                searchGateway = search,
                clock = clock,
                config = E2EFixtures.playbackConfig(),
            ),
            config = E2EFixtures.agentConfig(),
        )
        val ws = openE2ESession(controller)
        val scenarios = scenarioRuns()
        val records = mutableListOf<E2ERunRecord>()

        scenarios.forEachIndexed { index, scenario ->
            device.reset(E2EFixtures.scriptFor(scenario))
            search.enqueueSuccess(
                resultCount = 1,
                totalSources = 32,
                cards = listOf(SearchCard("庆余年", "玩偶哥哥┃4K弹幕", "全36集", "0.2.0")),
            )
            llm.beginTask(scenario.expectedSuccess)
            val actionStart = device.actions.size
            val clockStart = clock.nowMillis()

            ws.sendClientMessage(ClientMessage.Text(E2E_TASK_TEXT))
            val terminal = ws.receiveE2ETerminal()
            val actions = device.actions.drop(actionStart)

            records += E2ERunRecord(
                index = index + 1,
                scenario = scenario,
                success = terminal.success,
                agentSteps = terminal.messages.count { it is ServerMessage.AgentStep },
                deviceActions = actions.size,
                simulatedMillis = clock.nowMillis() - clockStart,
                summary = terminal.summary,
                failureReason = terminal.failureReason,
            )
            assertScenarioBehavior(index + 1, scenario, terminal, actions)
        }

        assertEquals(20, records.size)
        val successCount = records.count { it.success }
        assertTrue(
            successCount * 100 >= records.size * 80,
            "成功率必须不低于 80%，实际 $successCount/${records.size}",
        )
        assertTrue(records.filter { !it.success }.all { !it.failureReason.isNullOrBlank() })

        val report = writeOfflineReport(records)
        assertTrue(report.exists(), "必须输出离线 E2E 报告")
        val content = report.readText(Charsets.UTF_8)
        assertTrue(content.contains("成功率"))
        assertTrue(content.contains("正常源直接起播"))
        assertTrue(content.contains("首源黑屏后自动换源"))
        assertTrue(content.contains("首源 VIP 后跳过换源"))

        val payload = records.joinToString("\n") { it.summary.orEmpty() + it.failureReason.orEmpty() }
        assertFalse(payload.contains("m3u8"))
        assertFalse(payload.contains("token="))
        assertFalse(payload.contains("http://"))

        ws.close()
    }

    /** 7 次正常源、6 次黑屏换源、5 次 VIP 换源、2 次无可用来源，共 20 次。 */
    private fun scenarioRuns(): List<SourceScenario> = buildList {
        repeat(7) { add(SourceScenario.NORMAL) }
        repeat(6) { add(SourceScenario.BLACK_SCREEN) }
        repeat(5) { add(SourceScenario.VIP_BLOCKED) }
        repeat(2) { add(SourceScenario.NO_USABLE_SOURCE) }
    }

    private fun assertScenarioBehavior(
        index: Int,
        scenario: SourceScenario,
        terminal: E2ETerminal,
        actions: List<DeviceAction>,
    ) {
        val taps = actions.filterIsInstance<DeviceAction.Tap>().mapNotNull { it.nodeId }
        val switchTaps = sourceSwitchTaps(actions)
        val tools = terminal.messages.filterIsInstance<ServerMessage.AgentStep>()
            .map { "${it.tool}:${it.summary}" }
        val context = "第 $index 次（${scenario.label}）taps=$taps switch=$switchTaps tools=$tools " +
            "summary=${terminal.summary} failure=${terminal.failureReason}"
        when (scenario) {
            SourceScenario.NORMAL -> {
                assertTrue(terminal.success, context)
                assertTrue(taps.contains("0.2.0"), "正常源应点击搜索结果卡片：$context")
                assertTrue(switchTaps.isEmpty(), "正常源不应打开快速搜索换源：$context")
            }

            SourceScenario.BLACK_SCREEN -> {
                assertTrue(terminal.success)
                assertTrue(taps.contains("0.10"), "黑屏后应打开快速搜索")
                assertEquals("0.2.1", switchTaps.firstOrNull(), "黑屏后应选择下一个来源")
                assertTrue(
                    actions.contains(DeviceAction.PressKey(Key.BACK, 1)),
                    "从黑屏播放页返回详情页应发送返回键",
                )
                assertTrue(
                    actions.any { it is DeviceAction.ScreenshotAction },
                    "黑屏判定应使用截图信号",
                )
            }

            SourceScenario.VIP_BLOCKED -> {
                assertTrue(terminal.success)
                assertTrue(taps.contains("0.10"), "VIP 源应打开快速搜索")
                assertEquals("0.2.1", switchTaps.firstOrNull(), "VIP 源应跳过并选择下一个来源")
                assertFalse(
                    actions.contains(DeviceAction.PressKey(Key.BACK, 1)),
                    "VIP 源未进入播放页，不应按返回键",
                )
            }

            SourceScenario.NO_USABLE_SOURCE -> {
                assertFalse(terminal.success)
                assertTrue(terminal.failureReason.orEmpty().contains("TOOL_FAILED"))
                assertTrue(taps.contains("0.10"), "应尝试打开快速搜索")
                assertTrue(switchTaps.isEmpty(), "来源为空时不应点击任何来源")
            }
        }
    }

    private data class E2ETerminal(
        val messages: List<ServerMessage>,
        val success: Boolean,
        val summary: String?,
        val failureReason: String?,
    )

    private suspend fun DefaultClientWebSocketSession.receiveE2ETerminal(): E2ETerminal =
        withTimeout(15_000) {
            val messages = mutableListOf<ServerMessage>()
            var terminal: E2ETerminal? = null
            while (terminal == null) {
                val message = receiveMessage()
                messages += message
                terminal = when (message) {
                    is ServerMessage.TaskDone -> E2ETerminal(
                        messages = messages.toList(),
                        success = true,
                        summary = message.summary,
                        failureReason = null,
                    )

                    is ServerMessage.Error -> E2ETerminal(
                        messages = messages.toList(),
                        success = false,
                        summary = null,
                        failureReason = "${message.code ?: "ERROR"}: ${message.message}",
                    )

                    is ServerMessage.State -> if (message.state == "cancelled") {
                        E2ETerminal(
                            messages = messages.toList(),
                            success = false,
                            summary = null,
                            failureReason = "CANCELLED: ${message.detail.orEmpty()}",
                        )
                    } else {
                        null
                    }

                    else -> null
                }
            }
            terminal
        }

}
