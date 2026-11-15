package com.ohmytv.testkit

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
import com.ohmytv.core.device.Screenshot
import com.ohmytv.core.device.SwipeDirection

/** 假设备网关收到的动作，测试用它断言外部行为。 */
sealed interface DeviceAction {
    data class LaunchApp(val packageName: String) : DeviceAction

    data class Tap(
        val nodeId: String?,
        val x: Int?,
        val y: Int?,
        val expectedText: String? = null,
        val expectedResourceId: String? = null,
        val expectedBounds: Bounds? = null,
        val expectedObservation: Observation? = null,
    ) : DeviceAction

    data class SetText(val nodeId: String, val text: String, val submit: Boolean) : DeviceAction

    data class PressKey(val key: Key, val count: Int) : DeviceAction

    data class Swipe(val direction: SwipeDirection, val durationMs: Long) : DeviceAction

    data class ScreenshotAction(val reason: String) : DeviceAction

    data object Observe : DeviceAction

    data class DumpUi(val reason: String?) : DeviceAction

    data object ReadMediaState : DeviceAction

    data class SetVolume(val level: Int) : DeviceAction

    data class Wait(val ms: Long) : DeviceAction
}

/**
 * 可控设备网关：测试预设观测、截图和媒体状态，并记录收到的动作原语。
 */
class FakeDeviceGateway(
    @Volatile var observation: Observation = Observation(),
    @Volatile var mediaState: MediaState = MediaState(playbackState = PlaybackState.IDLE),
    @Volatile var screenshot: Screenshot = Screenshot(bytes = null, isBlack = true),
    @Volatile var failNext: ActionResult? = null,
    @Volatile var deviceStatus: DeviceStatus = DEFAULT_STATUS,
    /** 非空时覆盖 foregroundPackage 返回值；为空则回退观测到的包名。 */
    @Volatile var foregroundPackageOverride: String? = null,
) : DeviceGateway {
    private val recorded = mutableListOf<DeviceAction>()

    override fun status(): DeviceStatus = deviceStatus

    val actions: List<DeviceAction>
        get() = synchronized(recorded) { recorded.toList() }

    private fun record(action: DeviceAction): ActionResult {
        synchronized(recorded) { recorded += action }
        val failure = failNext
        if (failure != null) {
            failNext = null
            return failure
        }
        return ActionResult(success = true)
    }

    override suspend fun launchApp(packageName: String): ActionResult =
        record(DeviceAction.LaunchApp(packageName))

    override suspend fun observe(): Observation {
        synchronized(recorded) { recorded += DeviceAction.Observe }
        return observation
    }

    override suspend fun dumpUi(reason: String?): Observation {
        synchronized(recorded) { recorded += DeviceAction.DumpUi(reason) }
        return observation
    }

    override suspend fun tap(
        nodeId: String?,
        x: Int?,
        y: Int?,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
        expectedObservation: Observation?,
    ): ActionResult = record(
        DeviceAction.Tap(
            nodeId,
            x,
            y,
            expectedText,
            expectedResourceId,
            expectedBounds,
            expectedObservation,
        ),
    )

    override suspend fun setText(
        nodeId: String,
        text: String,
        submit: Boolean,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
    ): ActionResult = record(DeviceAction.SetText(nodeId, text, submit))

    override suspend fun pressKey(key: Key, count: Int): ActionResult =
        record(DeviceAction.PressKey(key, count))

    override suspend fun swipe(direction: SwipeDirection, durationMs: Long): ActionResult =
        record(DeviceAction.Swipe(direction, durationMs))

    override suspend fun screenshot(reason: String): Screenshot {
        synchronized(recorded) { recorded += DeviceAction.ScreenshotAction(reason) }
        return screenshot
    }

    override suspend fun mediaState(): MediaState {
        synchronized(recorded) { recorded += DeviceAction.ReadMediaState }
        return mediaState
    }

    override suspend fun foregroundPackage(): String? =
        foregroundPackageOverride ?: observation.packageName

    override suspend fun setVolume(level: Int): ActionResult =
        record(DeviceAction.SetVolume(level))

    override suspend fun waitFor(ms: Long) {
        synchronized(recorded) { recorded += DeviceAction.Wait(ms) }
    }

    companion object {
        /** 测试默认值：无障碍通道可用，不声称支持截图和媒体状态。 */
        val DEFAULT_STATUS: DeviceStatus = DeviceStatus(
            channel = DeviceChannel.ACCESSIBILITY,
            available = true,
            capabilities = DeviceCapabilities(
                observe = true,
                tap = true,
                setText = true,
                pressKey = true,
                launchApp = true,
            ),
            message = "无障碍通道已就绪",
        )
    }
}
