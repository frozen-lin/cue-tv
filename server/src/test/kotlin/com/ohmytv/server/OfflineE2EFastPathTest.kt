package com.ohmytv.server

import com.ohmytv.core.cache.DefaultTaskCache
import com.ohmytv.core.cache.InMemoryTaskCacheStore
import com.ohmytv.core.cache.TaskCacheMatcher
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.ScreenSize
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.llm.LlmMessage
import com.ohmytv.core.llm.LlmResponse
import com.ohmytv.core.llm.LlmToolCall
import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.ServerMessage
import com.ohmytv.testkit.DeviceScript
import com.ohmytv.testkit.FakeClock
import com.ohmytv.testkit.FakeDeviceGateway
import com.ohmytv.testkit.FakeLlm
import com.ohmytv.testkit.FakeSearchGateway
import com.ohmytv.testkit.ScriptedDeviceGateway
import io.ktor.server.testing.testApplication
import io.ktor.websocket.close
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * 快路径的离线 E2E：首次慢路径写缓存，第二次命中且不调用 LLM，
 * 第三次回放失败后回退慢路径。全部通过真实 WebSocket 边界断言。
 */
class OfflineE2EFastPathTest {

    @Test
    fun `快路径命中后不再调用 LLM 且回放失败时回退慢路径`() = testApplication {
        val clock = FakeClock()
        val store = InMemoryTaskCacheStore()
        val cache = DefaultTaskCache(store, TaskCacheMatcher(), clock)
        val device = ScriptedDeviceGateway(deviceStatus = cacheDeviceStatus)
        val search = FakeSearchGateway()
        val llm = FakeLlm()
        val controller = startAgent(
            clock = clock,
            deviceGateway = device,
            llmClient = llm,
            searchGateway = search,
            taskCache = cache,
            targetAppVersion = "5.0.46",
            config = fastPathConfig(),
        )
        val ws = openE2ESession(controller)

        // 第一次：慢路径完成并写入缓存。
        device.reset(DeviceScript(observations = listOf(home, searchPage, detailPage)))
        search.enqueueSuccess(1, 1)
        llm.enqueue(
            toolResponse("launch_app", """{"packageName":"com.huawei.himovceie"}"""),
            toolResponse("search", """{"keyword":"庆余年"}"""),
            toolResponse(
                "finish",
                """{"success":true,"summary":"已开始播放庆余年","title":"庆余年","episode":1}""",
            ),
        )
        ws.sendClientMessage(ClientMessage.Text(E2E_TASK_TEXT))
        val first = ws.receiveAgentFlow()
        assertIs<ServerMessage.TaskDone>(first.last())
        assertEquals(3, llm.requests.size)
        assertEquals(1, store.all().size)
        assertTrue(
            first.filterIsInstance<ServerMessage.AgentStep>().all { it.path == "slow_path" },
            "首次任务应全部走慢路径",
        )

        // 第二次：相同意图命中快路径，LLM 不应被调用。
        val llmCallsBeforeFastPath = llm.requests.size
        device.reset(DeviceScript(observations = listOf(home, searchPage, detailPage)))
        search.enqueueSuccess(1, 1)
        ws.sendClientMessage(ClientMessage.Text(E2E_TASK_TEXT))
        val second = ws.receiveAgentFlow()
        assertIs<ServerMessage.TaskDone>(second.last())
        assertEquals(llmCallsBeforeFastPath, llm.requests.size, "快路径命中时不得调用 LLM")
        assertTrue(
            second.filterIsInstance<ServerMessage.AgentStep>()
                .any { it.path == "fast_path_hit" && it.cacheStatus == "fast_path_hit" },
            "网页应收到快路径命中状态",
        )

        // 第三次：界面与缓存锚点不符，回放失败后回退慢路径。
        val wrongPage = page("加载失败", "id/error")
        device.reset(DeviceScript(observations = listOf(home, wrongPage)))
        llm.enqueue(toolResponse("finish", """{"success":true,"summary":"慢路径完成"}"""))
        ws.sendClientMessage(ClientMessage.Text(E2E_TASK_TEXT))
        val third = ws.receiveAgentFlow()
        assertIs<ServerMessage.TaskDone>(third.last())
        val steps = third.filterIsInstance<ServerMessage.AgentStep>()
        assertTrue(
            steps.any { it.tool == "cache" && it.path == "fast_path_fallback" },
            "回放失败应推送回退状态",
        )
        assertTrue(
            steps.any { it.tool == "finish" && it.path == "fast_path_fallback" },
            "回退后的慢路径步骤应标记为 fast_path_fallback",
        )
        assertEquals(1, store.all().first().failureCount)
        ws.close()
    }

    private val home = page("桌面", "id/home", focused = true)
    private val searchPage = page("搜索页", "id/search")
    private val detailPage = page("详情页", "id/detail")

    private val cacheDeviceStatus = FakeDeviceGateway.DEFAULT_STATUS.copy(
        screenSize = ScreenSize(1920, 1080),
    )

    private fun fastPathConfig(): TvAgentConfig = TvAgentConfig(
        authTimeoutMillis = 1_000L,
        targetPackageName = "com.huawei.himovceie",
        agentPlannerEnabled = false,
        agentNotetakerEnabled = false,
        agentMaxSteps = 10,
        agentTimeoutMillis = 30_000L,
        agentLlmTimeoutMillis = 5_000L,
        agentConfirmationTimeoutMillis = 500L,
    )

    private fun toolResponse(name: String, arguments: String = "{}"): LlmResponse = LlmResponse(
        message = LlmMessage(
            role = "assistant",
            content = "执行 $name",
            toolCalls = listOf(LlmToolCall(id = "call-$name", name = name, argumentsJson = arguments)),
        ),
        finishReason = "tool_calls",
    )

    private fun page(
        text: String,
        resourceId: String,
        focused: Boolean = false,
    ): Observation = Observation(
        packageName = "com.huawei.himovceie",
        nodes = listOf(
            UiNode(
                nodeId = "0.0",
                text = text,
                resourceId = resourceId,
                bounds = Bounds(0, 0, 200, 100),
                focused = focused,
            ),
        ),
    )
}
