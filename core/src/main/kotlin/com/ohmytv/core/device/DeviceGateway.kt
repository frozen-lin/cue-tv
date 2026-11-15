package com.ohmytv.core.device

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
    /** 节点过多被截断时为 true，调用方仍可安全使用已有节点。 */
    val truncated: Boolean = false,
    /** 读取失败时的结构化错误；为空表示读取成功。 */
    val error: String? = null,
    /** 产生该快照的通道；点击时用于校验来源，默认未知。 */
    val source: DeviceChannel? = null,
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
    /** 当前通道不支持该动作；与执行失败区分，便于提示开启对应通道。 */
    val unsupported: Boolean = false,
    /** 不支持时的结构化原因，例如需要无障碍服务。 */
    val reason: String? = null,
)

/** 屏幕尺寸，单位为像素。 */
data class ScreenSize(
    val width: Int,
    val height: Int,
)

/** 当前生效的控制通道。 */
enum class DeviceChannel {
    NONE,
    ACCESSIBILITY,
    SHIZUKU,
}

/** 控制通道支持的动作能力，供网页和 Agent 判断可用范围。 */
data class DeviceCapabilities(
    val observe: Boolean = false,
    val tap: Boolean = false,
    val setText: Boolean = false,
    val pressKey: Boolean = false,
    val launchApp: Boolean = false,
    val screenshot: Boolean = false,
    val mediaState: Boolean = false,
    val dumpUi: Boolean = false,
    val swipe: Boolean = false,
)

/** 控制通道状态，包含降级原因和激活引导。 */
data class DeviceStatus(
    val channel: DeviceChannel,
    val available: Boolean,
    val capabilities: DeviceCapabilities = DeviceCapabilities(),
    val message: String? = null,
    /** 通道不可用时的可操作引导，例如启用无障碍服务。 */
    val activationHint: String? = null,
    /** Shizuku 的五状态；无障碍通道也会带上当前检测结果。 */
    val shizukuState: ShizukuState? = null,
    /** 已知屏幕尺寸，供坐标校验使用。 */
    val screenSize: ScreenSize? = null,
    /** 无障碍通道是否可用；组合网关据此在 Shizuku 主通道下仍优先无障碍。 */
    val accessibilityAvailable: Boolean = false,
)

/**
 * 控制通道统一接口。Shizuku 与无障碍通道都实现该接口，
 * 具体能力差异由实现返回明确错误。
 */
interface DeviceGateway {
    /** 同步返回当前通道状态，不触发任何设备操作。 */
    fun status(): DeviceStatus

    suspend fun launchApp(packageName: String): ActionResult

    suspend fun observe(): Observation

    /**
     * 显式读取 UI 树。复合通道优先使用无障碍快照，失败时回退
     * Shizuku 的 uiautomator dump；其他通道默认复用 [observe]。
     */
    suspend fun dumpUi(reason: String? = null): Observation = observe()

    /**
     * 点击节点。期望值来自调用方提供的观测快照，用于在动态界面中拒绝过期节点路径。
     * [expectedObservation] 为空时由实现自行回退最近一次观测。
     */
    suspend fun tap(
        nodeId: String? = null,
        x: Int? = null,
        y: Int? = null,
        expectedText: String? = null,
        expectedResourceId: String? = null,
        expectedBounds: Bounds? = null,
        expectedObservation: Observation? = null,
    ): ActionResult

    /**
     * 写入文本。[submit] 为 true 时必须真正提交；无法提交时返回结构化错误。
     * 期望值来自上一次观测，跨通道写入前用于确认节点没有变化。
     */
    suspend fun setText(
        nodeId: String,
        text: String,
        submit: Boolean,
        expectedText: String? = null,
        expectedResourceId: String? = null,
        expectedBounds: Bounds? = null,
    ): ActionResult

    suspend fun pressKey(key: Key, count: Int = 1): ActionResult

    suspend fun swipe(direction: SwipeDirection, durationMs: Long): ActionResult

    suspend fun screenshot(reason: String): Screenshot

    suspend fun mediaState(): MediaState

    suspend fun waitFor(ms: Long)

    /**
     * 读取当前前台包名，用于校验启动结果。
     * 默认复用 [observe]；读取失败时返回 null，调用方应视为“无法确认”而不是失败。
     */
    suspend fun foregroundPackage(): String? =
        runCatching { observe().packageName }.getOrNull()

    /**
     * 设置媒体音量到指定档位。
     * 只有平台层实现的音频控制才能提供；默认返回不支持，避免伪成功。
     */
    suspend fun setVolume(level: Int): ActionResult = ActionResult(
        success = false,
        unsupported = true,
        reason = "当前控制通道不支持精确设置音量",
    )
}
