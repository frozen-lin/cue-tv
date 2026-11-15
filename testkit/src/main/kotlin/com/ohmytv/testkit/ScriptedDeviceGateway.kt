package com.ohmytv.testkit

import com.ohmytv.core.device.ActionResult
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.DeviceStatus
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.Screenshot
import com.ohmytv.core.device.SwipeDirection

/**
 * 按脚本依次返回观测、截图和媒体状态的设备网关，同时记录收到的全部动作原语。
 *
 * 与 [FakeDeviceGateway] 互补：后者适合“设置一次、多次读取”的简单场景；
 * 本类适合回放多步轨迹，例如“先看到首页、再看到搜索结果、最后看到播放页”。
 *
 * 脚本耗尽后的行为见 [DeviceScript]：每一类重复返回最后一个元素；
 * 列表为空时返回该类默认值。
 */
class ScriptedDeviceGateway(
    script: DeviceScript = DeviceScript(),
    @Volatile var deviceStatus: DeviceStatus = FakeDeviceGateway.DEFAULT_STATUS,
) : DeviceGateway {

    private val lock = Any()

    override fun status(): DeviceStatus = deviceStatus
    private var observationCursor = Cursor(script.observations, Observation())
    private var screenshotCursor = Cursor(
        script.screenshots,
        Screenshot(bytes = null, isBlack = true),
    )
    private var mediaStateCursor = Cursor(
        script.mediaStates,
        MediaState(playbackState = PlaybackState.UNKNOWN),
    )
    private var actionCursor = Cursor(script.actionResults, ActionResult(success = true))
    private val recorded = mutableListOf<DeviceAction>()

    /** 最近一次观测；前台包名校验复用该值，不额外消耗脚本游标。 */
    @Volatile
    private var lastObservation: Observation = Observation()

    /**
     * 替换脚本并重置四类游标，已记录的动作序列保留。
     *
     * 连续多任务测试可以复用同一个网关，同时按任务切换观测和媒体状态。
     */
    fun reset(script: DeviceScript = DeviceScript()) = synchronized(lock) {
        observationCursor = Cursor(script.observations, Observation())
        screenshotCursor = Cursor(
            script.screenshots,
            Screenshot(bytes = null, isBlack = true),
        )
        mediaStateCursor = Cursor(
            script.mediaStates,
            MediaState(playbackState = PlaybackState.UNKNOWN),
        )
        actionCursor = Cursor(script.actionResults, ActionResult(success = true))
    }

    /** 已收到的动作原语快照，按调用顺序排列。 */
    val actions: List<DeviceAction>
        get() = synchronized(lock) { recorded.toList() }

    override suspend fun launchApp(packageName: String): ActionResult =
        record(DeviceAction.LaunchApp(packageName))

    override suspend fun observe(): Observation = synchronized(lock) {
        recorded += DeviceAction.Observe
        observationCursor.next().also { lastObservation = it }
    }

    /** 前台包名不消耗观测游标：启动校验不应打乱脚本化的界面序列。 */
    override suspend fun foregroundPackage(): String? = synchronized(lock) {
        lastObservation.packageName
    }

    override suspend fun dumpUi(reason: String?): Observation = synchronized(lock) {
        recorded += DeviceAction.DumpUi(reason)
        observationCursor.next().also { lastObservation = it }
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

    override suspend fun screenshot(reason: String): Screenshot = synchronized(lock) {
        recorded += DeviceAction.ScreenshotAction(reason)
        screenshotCursor.next()
    }

    override suspend fun mediaState(): MediaState = synchronized(lock) {
        recorded += DeviceAction.ReadMediaState
        mediaStateCursor.next()
    }

    override suspend fun waitFor(ms: Long) {
        synchronized(lock) { recorded += DeviceAction.Wait(ms) }
    }

    private fun record(action: DeviceAction): ActionResult = synchronized(lock) {
        recorded += action
        actionCursor.next()
    }

    /** 顺序游标：耗尽后停留在最后一项。 */
    private class Cursor<T>(private val items: List<T>, private val fallback: T) {
        private var index = 0

        fun next(): T {
            if (items.isEmpty()) {
                return fallback
            }
            val value = items[index]
            if (index < items.lastIndex) {
                index++
            }
            return value
        }
    }
}
