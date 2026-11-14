package com.ohmytv.core.apps.tvbox.search

import com.ohmytv.core.search.SearchTransport
import com.ohmytv.core.search.TransportResponse

import com.ohmytv.core.device.ActionResult
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.DeviceCapabilities
import com.ohmytv.core.device.DeviceChannel
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.DeviceStatus
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.Screenshot
import com.ohmytv.core.device.SwipeDirection

internal class FakeSearchTransport(
    private val handler: suspend (String, Map<String, String>) -> TransportResponse,
) : SearchTransport {
    val calls = mutableListOf<Pair<String, Map<String, String>>>()

    override suspend fun postForm(url: String, fields: Map<String, String>): TransportResponse {
        calls += url to fields
        return handler(url, fields)
    }
}

internal class FakeUiSearchExecutor(private val attempt: UiSearchAttempt) : UiSearchExecutor {
    val keywords = mutableListOf<String>()

    val calls: Int
        get() = keywords.size

    override suspend fun search(keyword: String): UiSearchAttempt {
        keywords += keyword
        return attempt
    }
}

internal class ThrowingUiSearchExecutor : UiSearchExecutor {
    var calls: Int = 0
        private set

    override suspend fun search(keyword: String): UiSearchAttempt {
        calls += 1
        throw IllegalStateException("界面搜索异常")
    }
}

/** 按顺序返回观测的假设备网关，最后一个观测会重复返回。 */
internal class SequencedObservationGateway(
    private val observations: List<Observation>,
    private val status: DeviceStatus = availableStatus(),
) : DeviceGateway {
    private var index = 0

    val observeCalls: Int
        get() = index

    override fun status(): DeviceStatus = status

    override suspend fun observe(): Observation {
        val observation = observations[minOf(index, observations.lastIndex)]
        index += 1
        return observation
    }

    override suspend fun launchApp(packageName: String): ActionResult = ActionResult(success = true)
    override suspend fun tap(
        nodeId: String?,
        x: Int?,
        y: Int?,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
        expectedObservation: Observation?,
    ): ActionResult = ActionResult(success = true)

    override suspend fun setText(
        nodeId: String,
        text: String,
        submit: Boolean,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
    ): ActionResult = ActionResult(success = true)

    override suspend fun pressKey(key: Key, count: Int): ActionResult = ActionResult(success = true)
    override suspend fun swipe(direction: SwipeDirection, durationMs: Long): ActionResult =
        ActionResult(success = true)

    override suspend fun screenshot(reason: String): Screenshot = Screenshot(bytes = null, isBlack = true)
    override suspend fun mediaState(): MediaState = MediaState()
    override suspend fun waitFor(ms: Long) = Unit
}

internal sealed interface RecordedAction {
    data class Tap(val nodeId: String?) : RecordedAction
    data class SetText(val nodeId: String, val text: String, val submit: Boolean) : RecordedAction
    data class PressKey(val key: Key) : RecordedAction
    data class LaunchApp(val packageName: String) : RecordedAction
    data object Observe : RecordedAction
    data class Wait(val ms: Long) : RecordedAction
}

/**
 * 界面搜索测试用设备网关。
 *
 * 提交搜索后返回结果页，用于验证回退流程的动作顺序。
 */
internal class FallbackDeviceGateway(
    initialObservation: Observation,
    private val resultsObservation: Observation = initialObservation,
    private val status: DeviceStatus = availableStatus(),
    private val submitNodeId: String? = null,
    private val tapDestinations: Map<String, Observation> = emptyMap(),
    private val failTapNodeIds: Set<String> = emptySet(),
    private val failSetText: Boolean = false,
    private val failPressKey: Boolean = false,
    private val failLaunch: Boolean = false,
    private val observationAfterLaunch: Observation? = null,
) : DeviceGateway {
    private val recorded = mutableListOf<RecordedAction>()
    private var observation = initialObservation
    private var submitted = false

    val actions: List<RecordedAction>
        get() = recorded.toList()

    override fun status(): DeviceStatus = status

    override suspend fun observe(): Observation {
        recorded += RecordedAction.Observe
        return if (submitted) resultsObservation else observation
    }

    override suspend fun launchApp(packageName: String): ActionResult {
        recorded += RecordedAction.LaunchApp(packageName)
        if (failLaunch) {
            return ActionResult(success = false, error = "启动失败")
        }
        observationAfterLaunch?.let { observation = it }
        return ActionResult(success = true)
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
        recorded += RecordedAction.Tap(nodeId)
        if (nodeId in failTapNodeIds) {
            return ActionResult(success = false, error = "点击失败")
        }
        tapDestinations[nodeId]?.let { observation = it }
        if (nodeId != null && nodeId == submitNodeId) {
            submitted = true
        }
        return ActionResult(success = true)
    }

    override suspend fun setText(
        nodeId: String,
        text: String,
        submit: Boolean,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
    ): ActionResult {
        recorded += RecordedAction.SetText(nodeId, text, submit)
        return if (failSetText) {
            ActionResult(success = false, error = "输入失败")
        } else {
            ActionResult(success = true)
        }
    }

    override suspend fun pressKey(key: Key, count: Int): ActionResult {
        recorded += RecordedAction.PressKey(key)
        if (failPressKey) {
            return ActionResult(success = false, error = "按键失败")
        }
        if (key == Key.DPAD_CENTER) {
            submitted = true
        }
        return ActionResult(success = true)
    }

    override suspend fun swipe(direction: SwipeDirection, durationMs: Long): ActionResult =
        ActionResult(success = true)

    override suspend fun screenshot(reason: String): Screenshot = Screenshot(bytes = null, isBlack = true)
    override suspend fun mediaState(): MediaState = MediaState()

    override suspend fun waitFor(ms: Long) {
        recorded += RecordedAction.Wait(ms)
    }
}

internal fun availableStatus(): DeviceStatus = DeviceStatus(
    channel = DeviceChannel.ACCESSIBILITY,
    available = true,
    capabilities = DeviceCapabilities(
        observe = true,
        tap = true,
        setText = true,
        pressKey = true,
        launchApp = true,
    ),
)

internal fun unavailableStatus(): DeviceStatus = DeviceStatus(
    channel = DeviceChannel.NONE,
    available = false,
    message = "无障碍服务未启用",
)

internal fun emptyObservation(packageName: String = REAL_PACKAGE): Observation =
    Observation(packageName = packageName, nodes = emptyList())
