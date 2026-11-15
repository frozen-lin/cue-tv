package com.ohmytv.core.agent

import com.ohmytv.core.device.ActionResult
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.DeviceCapabilities
import com.ohmytv.core.device.DeviceChannel
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.DeviceStatus
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.ScreenSize
import com.ohmytv.core.device.Screenshot
import com.ohmytv.core.device.SwipeDirection
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.LlmException
import com.ohmytv.core.llm.LlmMessage
import com.ohmytv.core.llm.LlmRequest
import com.ohmytv.core.llm.LlmResponse
import com.ohmytv.core.llm.LlmToolCall
import com.ohmytv.core.playback.PlaybackRequest
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.core.playback.PlaybackRunner
import com.ohmytv.core.playback.PlaybackStep
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.search.SearchOutcome
import com.ohmytv.core.time.Clock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 构造一个 UI 节点。 */
fun node(
    nodeId: String,
    text: String? = null,
    resourceId: String? = null,
    clickable: Boolean = false,
    focused: Boolean = false,
): UiNode = UiNode(
    nodeId = nodeId,
    text = text,
    resourceId = resourceId,
    bounds = Bounds(0, 0, 200, 100),
    clickable = clickable,
    focused = focused,
)

fun observation(
    vararg nodes: UiNode,
    packageName: String = "com.huawei.himovceie",
): Observation = Observation(packageName = packageName, nodes = nodes.toList())

fun arguments(vararg pairs: Pair<String, JsonElement>): kotlinx.serialization.json.JsonObject =
    buildJsonObject { pairs.forEach { (key, value) -> put(key, value) } }

fun toolCall(
    name: String,
    arguments: kotlinx.serialization.json.JsonObject = kotlinx.serialization.json.JsonObject(emptyMap()),
    thought: String? = null,
): AgentToolCall = AgentToolCall(name = name, arguments = arguments, thought = thought)

fun toolResponse(name: String, argumentsJson: String = "{}", thought: String = "执行下一步"): LlmResponse =
    LlmResponse(
        message = LlmMessage(
            role = "assistant",
            content = thought,
            toolCalls = listOf(LlmToolCall(id = "call-$name", name = name, argumentsJson = argumentsJson)),
        ),
        finishReason = "tool_calls",
    )

fun textResponse(content: String): LlmResponse =
    LlmResponse(message = LlmMessage(role = "assistant", content = content), finishReason = "stop")

fun intArg(value: Int): JsonPrimitive = JsonPrimitive(value)
fun stringArg(value: String): JsonPrimitive = JsonPrimitive(value)
fun boolArg(value: Boolean): JsonPrimitive = JsonPrimitive(value)

/** 按队列返回预设响应的 LLM，并记录全部请求。 */
class QueueLlm(vararg responses: LlmResponse) : LlmClient {
    private val queue = ArrayDeque(responses.toList())
    val requests = mutableListOf<LlmRequest>()

    override suspend fun complete(request: LlmRequest): LlmResponse {
        requests += request
        return queue.removeFirstOrNull() ?: error("QueueLlm 没有剩余响应")
    }

    fun remaining(): Int = queue.size
}

/** 固定抛出 LLM 错误的客户端。 */
class ThrowingLlm(private val error: LlmException) : LlmClient {
    override suspend fun complete(request: LlmRequest): LlmResponse = throw error
}

/** 手动推进的时钟。 */
class TestClock(
    private var currentMillis: Long = 0L,
    private val incrementOnRead: Long = 0L,
) : Clock {
    override fun nowMillis(): Long {
        val value = currentMillis
        currentMillis += incrementOnRead
        return value
    }

    override suspend fun sleep(ms: Long) {
        currentMillis += ms
    }

    fun advanceBy(ms: Long) {
        currentMillis += ms
    }
}

/** 可控设备网关，记录动作原语。 */
class StubDevice(
    var observation: Observation = observation(node("0.0", text = "首页")),
    var mediaState: MediaState = MediaState(playbackState = PlaybackState.IDLE),
    var deviceStatus: DeviceStatus = DEFAULT_STATUS,
    var actionResult: ActionResult = ActionResult(success = true),
    var screenshotResult: Screenshot = Screenshot(bytes = null, isBlack = false),
    /** 非空时作为 foregroundPackage 的返回值；为空表示无法确认前台。 */
    var foregroundPackageValue: String? = null,
    var volumeResult: ActionResult = ActionResult(success = true),
) : DeviceGateway {
    val volumeLevels = mutableListOf<Int>()
    val actions = mutableListOf<String>()
    private val observationQueue = ArrayDeque<Observation>()

    fun enqueueObservations(vararg observations: Observation) {
        observationQueue.addAll(observations)
    }

    override fun status(): DeviceStatus = deviceStatus

    override suspend fun launchApp(packageName: String): ActionResult {
        actions += "launch:$packageName"
        return actionResult
    }

    override suspend fun observe(): Observation {
        actions += "observe"
        return if (observationQueue.isNotEmpty()) observationQueue.removeFirst() else observation
    }

    override suspend fun tap(
        nodeId: String?,
        x: Int?,
        y: Int?,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
        expectedObservation: Observation?,
    ): ActionResult {
        actions += "tap:${nodeId ?: "$x,$y"}"
        return actionResult
    }

    override suspend fun setText(
        nodeId: String,
        text: String,
        submit: Boolean,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
    ): ActionResult {
        actions += "set_text:$nodeId:$text"
        return actionResult
    }

    override suspend fun pressKey(key: Key, count: Int): ActionResult {
        actions += "key:${key.name}:$count"
        return actionResult
    }

    override suspend fun swipe(direction: SwipeDirection, durationMs: Long): ActionResult {
        actions += "swipe:${direction.name}:$durationMs"
        return actionResult
    }

    override suspend fun screenshot(reason: String): Screenshot {
        actions += "screenshot:$reason"
        return screenshotResult
    }

    override suspend fun mediaState(): MediaState {
        actions += "media_state"
        return mediaState
    }

    override suspend fun foregroundPackage(): String? = foregroundPackageValue

    override suspend fun setVolume(level: Int): ActionResult {
        volumeLevels += level
        actions += "set_volume:$level"
        return volumeResult
    }

    override suspend fun waitFor(ms: Long) {
        actions += "wait:$ms"
    }

    companion object {
        val DEFAULT_STATUS: DeviceStatus = DeviceStatus(
            channel = DeviceChannel.ACCESSIBILITY,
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
            screenSize = ScreenSize(1920, 1080),
        )
    }
}

fun agentConfig(
    maxSteps: Int = 30,
    totalTimeoutMs: Long = 300_000L,
    maxConsecutiveNoChange: Int = 3,
    maxConsecutiveFailure: Int = 3,
    plannerEnabled: Boolean = false,
    notetakerEnabled: Boolean = false,
    llmTimeoutMs: Long = 30_000L,
): AgentConfig = AgentConfig(
    maxSteps = maxSteps,
    totalTimeoutMs = totalTimeoutMs,
    maxConsecutiveNoChange = maxConsecutiveNoChange,
    maxConsecutiveFailure = maxConsecutiveFailure,
    plannerEnabled = plannerEnabled,
    notetakerEnabled = notetakerEnabled,
    llmTimeoutMs = llmTimeoutMs,
)

fun task(
    instruction: String = "打开影视仓搜索庆余年并播放",
    config: AgentConfig = agentConfig(),
    history: List<AgentTurn> = emptyList(),
    startedAt: Long = 0L,
): AgentTask = AgentTask(
    instruction = instruction,
    conversationId = "test-session",
    startedAt = startedAt,
    limits = config,
    conversationHistory = history,
)

/** 记录搜索关键词的假搜索网关。 */
class StubSearch(var outcome: SearchOutcome = SearchOutcome(success = true)) : SearchGateway {
    val keywords = mutableListOf<String>()

    override suspend fun search(keyword: String): SearchOutcome {
        keywords += keyword
        return outcome
    }
}

/** 记录起播请求的假编排器。 */
class RecordingPlaybackRunner(
    var result: PlaybackResult = PlaybackResult(success = true, step = PlaybackStep.DONE),
) : PlaybackRunner {
    val requests = mutableListOf<PlaybackRequest>()

    override suspend fun play(request: PlaybackRequest, isActive: () -> Boolean): PlaybackResult {
        requests += request
        return result
    }
}
