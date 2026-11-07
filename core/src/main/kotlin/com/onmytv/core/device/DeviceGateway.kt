package com.onmytv.core.device

/** 屏幕坐标范围，单位为像素。 */
data class Bounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

/** 无障碍节点树中的单个节点。 */
data class UiNode(
    val nodeId: String,
    val text: String? = null,
    val contentDescription: String? = null,
    val resourceId: String? = null,
    val className: String? = null,
    val bounds: Bounds,
    val clickable: Boolean = false,
    val focused: Boolean = false,
    val children: List<UiNode> = emptyList(),
)

/** 一次观测得到的 UI 快照。 */
data class Observation(
    val packageName: String? = null,
    val nodes: List<UiNode> = emptyList(),
    val timestampMs: Long = 0L,
)

/** 截图结果。部分视频源使用 Surface 渲染时只能得到黑屏。 */
class Screenshot(
    val bytes: ByteArray?,
    val isBlack: Boolean = false,
    val error: String? = null,
)

enum class PlaybackState {
    IDLE,
    PLAYING,
    PAUSED,
    BUFFERING,
    UNKNOWN,
}

data class MediaState(
    val playbackState: PlaybackState = PlaybackState.UNKNOWN,
    val positionMs: Long? = null,
    val durationMs: Long? = null,
    val volume: Int? = null,
)

/** 规格中固定的按键集合，不暴露任意 keycode。 */
enum class Key {
    DPAD_UP,
    DPAD_DOWN,
    DPAD_LEFT,
    DPAD_RIGHT,
    DPAD_CENTER,
    BACK,
    HOME,
    MEDIA_PLAY_PAUSE,
    VOLUME_UP,
    VOLUME_DOWN,
    MEDIA_FAST_FORWARD,
}

enum class SwipeDirection {
    UP,
    DOWN,
    LEFT,
    RIGHT,
}

data class ActionResult(
    val success: Boolean,
    val error: String? = null,
)

/**
 * 控制通道统一接口。Shizuku 与无障碍通道都实现该接口，
 * 具体能力差异由实现返回明确错误。
 */
interface DeviceGateway {
    suspend fun launchApp(packageName: String): ActionResult

    suspend fun observe(): Observation

    suspend fun tap(nodeId: String? = null, x: Int? = null, y: Int? = null): ActionResult

    suspend fun setText(nodeId: String, text: String, submit: Boolean): ActionResult

    suspend fun pressKey(key: Key, count: Int = 1): ActionResult

    suspend fun swipe(direction: SwipeDirection, durationMs: Long): ActionResult

    suspend fun screenshot(reason: String): Screenshot

    suspend fun mediaState(): MediaState

    suspend fun waitFor(ms: Long)
}
