package com.ohmytv.server

import com.ohmytv.core.cache.DefaultTaskCache
import com.ohmytv.core.cache.InMemoryTaskCacheStore
import com.ohmytv.core.cache.TaskCache
import com.ohmytv.core.cache.TaskCacheMatcher
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.ScreenSize
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.llm.LlmMessage
import com.ohmytv.core.llm.LlmResponse
import com.ohmytv.core.llm.LlmToolCall
import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.ProtocolJson
import com.ohmytv.protocol.ServerMessage
import com.ohmytv.testkit.DeviceScript
import com.ohmytv.testkit.FakeClock
import com.ohmytv.testkit.FakeDeviceGateway
import com.ohmytv.testkit.FakeLlm
import com.ohmytv.testkit.FakeSearchGateway
import com.ohmytv.testkit.ScriptedDeviceGateway
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.websocket.close
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgentCacheCommandTest {

    private val home = page("桌面", "id/home", focused = true)
    private val searchPage = page("搜索页", "id/search")
    private val detailPage = page("详情页", "id/detail")
    private val deviceStatus = FakeDeviceGateway.DEFAULT_STATUS.copy(
        screenSize = ScreenSize(1920, 1080),
    )

    @Test
    fun `第二次相似意图走快路径且不再调用 LLM`() {
        val store = InMemoryTaskCacheStore()
        val cache = DefaultTaskCache(store, TaskCacheMatcher(), FakeClock())
        lateinit var firstLlm: FakeLlm
        testApplication {
            firstLlm = populateCache(cache)
        }
        assertEquals(3, firstLlm.requests.size)
        assertEquals(1, store.all().size)

        testApplication {
            val secondLlm = FakeLlm()
            val secondSearch = FakeSearchGateway().apply { enqueueSuccess(1, 1) }
            val secondController = startAgent(
                deviceGateway = scriptedDevice(listOf(home, searchPage, detailPage)),
                llmClient = secondLlm,
                searchGateway = secondSearch,
                taskCache = cache,
                targetAppVersion = "5.0.46",
                config = agentConfig(),
            )
            val ws = openAgentSession(secondController)

            ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索繁花并播放"))
            val messages = ws.receiveAgent()

            val done = assertIs<ServerMessage.TaskDone>(messages.last())
            assertTrue(done.summary.contains("繁花"))
            assertTrue(secondLlm.requests.isEmpty())
            assertEquals(listOf("繁花"), secondSearch.searchedKeywords)
            val steps = messages.filterIsInstance<ServerMessage.AgentStep>()
            assertTrue(steps.isNotEmpty())
            assertTrue(steps.all { it.path == "fast_path_hit" && it.cacheStatus == "fast_path_hit" })
            ws.close()
        }
    }

    @Test
    fun `快路径回放失败后回退慢路径`() {
        val store = InMemoryTaskCacheStore()
        val cache = DefaultTaskCache(store, TaskCacheMatcher(), FakeClock())
        testApplication {
            populateCache(cache)
        }

        testApplication {
            val wrongPage = page("加载失败", "id/error")
            val secondLlm = FakeLlm().apply {
                enqueue(toolResponse("finish", """{"success":true,"summary":"慢路径完成"}"""))
            }
            val secondController = startAgent(
                deviceGateway = scriptedDevice(listOf(home, wrongPage)),
                llmClient = secondLlm,
                searchGateway = FakeSearchGateway(),
                taskCache = cache,
                targetAppVersion = "5.0.46",
                config = agentConfig(),
            )
            val ws = openAgentSession(secondController)

            ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
            val messages = ws.receiveAgent()

            assertIs<ServerMessage.TaskDone>(messages.last())
            assertEquals(1, secondLlm.requests.size)
            val steps = messages.filterIsInstance<ServerMessage.AgentStep>()
            assertTrue(steps.any { it.tool == "cache" && it.path == "fast_path_fallback" })
            assertTrue(steps.any { it.tool == "finish" && it.path == "fast_path_fallback" })
            assertEquals(1, store.all().first().failureCount)
            ws.close()
        }
    }

    @Test
    fun `网页包含快路径状态展示`() = testApplication {
        startAgent()

        val body = pairingClient().get("/").bodyAsText()

        assertTrue(body.contains("id=\"agent-cache-status\""))
        assertTrue(body.contains("fast_path_hit"))
        assertTrue(body.contains("fast_path_fallback"))
        assertTrue(body.contains("slow_path"))
    }

    @Test
    fun `AgentStep 路径字段向后兼容`() {
        val without = ProtocolJson.decodeFromString(
            ServerMessage.serializer(),
            """{"type":"agent_step","step":1}""",
        )
        val oldStep = assertIs<ServerMessage.AgentStep>(without)
        assertNull(oldStep.path)
        assertNull(oldStep.cacheStatus)

        val encoded = ProtocolJson.encodeToString(
            ServerMessage.serializer(),
            ServerMessage.AgentStep(
                step = 1,
                path = "fast_path_hit",
                cacheStatus = "fast_path_hit",
            ),
        )
        assertTrue(encoded.contains("\"path\":\"fast_path_hit\""))
        assertTrue(encoded.contains("\"cacheStatus\":\"fast_path_hit\""))
    }

    private suspend fun ApplicationTestBuilder.populateCache(cache: TaskCache): FakeLlm {
        val llm = FakeLlm().apply {
            enqueue(
                toolResponse("launch_app", """{"packageName":"com.huawei.himovceie"}"""),
                toolResponse("search", """{"keyword":"庆余年"}"""),
                toolResponse(
                    "finish",
                    """{"success":true,"summary":"已开始播放庆余年","title":"庆余年","episode":1}""",
                ),
            )
        }
        val controller = startAgent(
            deviceGateway = scriptedDevice(listOf(home, searchPage, detailPage)),
            llmClient = llm,
            searchGateway = FakeSearchGateway().apply { enqueueSuccess(1, 1) },
            taskCache = cache,
            targetAppVersion = "5.0.46",
            config = agentConfig(),
        )
        val ws = openAgentSession(controller)
        ws.sendClientMessage(ClientMessage.Text("打开影视仓搜索庆余年并播放"))
        val messages = ws.receiveAgent()
        assertIs<ServerMessage.TaskDone>(messages.last())
        ws.close()
        return llm
    }

    private fun scriptedDevice(observations: List<Observation>): ScriptedDeviceGateway =
        ScriptedDeviceGateway(
            script = DeviceScript(observations = observations),
            deviceStatus = deviceStatus,
        )

    private suspend fun ApplicationTestBuilder.openAgentSession(
        controller: TvAgentController,
    ): DefaultClientWebSocketSession {
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())
        return ws
    }

    private suspend fun DefaultClientWebSocketSession.receiveAgent(): List<ServerMessage> =
        withTimeout(10_000) {
            val messages = mutableListOf<ServerMessage>()
            var done = false
            while (!done) {
                val message = receiveMessage()
                messages += message
                when (message) {
                    is ServerMessage.TaskDone -> done = true
                    is ServerMessage.Error -> done = true
                    else -> Unit
                }
            }
            messages
        }

    private fun agentConfig(): TvAgentConfig = TvAgentConfig(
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
