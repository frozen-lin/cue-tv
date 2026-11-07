package com.ohmytv.core.device

/**
 * 组合 Shizuku 与无障碍通道。
 *
 * 路由规则：
 * - Shizuku 可用时优先承担观测、按键、启动应用、截图、媒体状态和滑动；
 * - 文本输入始终优先无障碍 `ACTION_SET_TEXT`；
 * - 点击必须路由到最近一次观测的来源通道，跨通道旧 nodeId 直接拒绝；
 * - Shizuku 不可用时降级为纯无障碍能力，并给出明确的激活引导。
 */
class CompositeDeviceGateway(
    private val shizuku: DeviceGateway,
    private val accessibility: DeviceGateway,
    private val shizukuStateProvider: () -> ShizukuState,
) : DeviceGateway {

    @Volatile
    private var lastObservationChannel: DeviceChannel? = null

    override fun status(): DeviceStatus {
        val state = shizukuStateProvider()
        val shizukuStatus = runCatching { shizuku.status() }.getOrNull()
        val accessibilityStatus = runCatching { accessibility.status() }.getOrNull()
        val shizukuReady = state.isReady() && shizukuStatus?.available == true

        if (shizukuReady) {
            val textInputAvailable = accessibilityStatus?.available == true
            return DeviceStatus(
                channel = DeviceChannel.SHIZUKU,
                available = true,
                capabilities = DeviceCapabilities(
                    observe = true,
                    tap = true,
                    setText = textInputAvailable,
                    pressKey = true,
                    launchApp = true,
                    screenshot = true,
                    mediaState = true,
                    dumpUi = true,
                    swipe = true,
                ),
                message = if (textInputAvailable) {
                    "Shizuku 通道已就绪，文本输入使用无障碍通道"
                } else {
                    "Shizuku 通道已就绪；无障碍未启用，暂不支持文本输入"
                },
                shizukuState = state,
                screenSize = shizukuStatus?.screenSize,
            )
        }

        if (accessibilityStatus?.available == true) {
            val capabilities = accessibilityStatus.capabilities
            return DeviceStatus(
                channel = DeviceChannel.ACCESSIBILITY,
                available = true,
                capabilities = DeviceCapabilities(
                    observe = capabilities.observe,
                    tap = capabilities.tap,
                    setText = capabilities.setText,
                    pressKey = capabilities.pressKey,
                    launchApp = capabilities.launchApp,
                    screenshot = false,
                    mediaState = false,
                    dumpUi = capabilities.observe,
                    swipe = false,
                ),
                message = "Shizuku 未就绪（${ShizukuGuidance.label(state)}），已降级为无障碍通道",
                activationHint = ShizukuGuidance.activationHint(state)
                    ?: accessibilityStatus.activationHint,
                shizukuState = state,
                screenSize = accessibilityStatus.screenSize ?: shizukuStatus?.screenSize,
            )
        }

        return DeviceStatus(
            channel = DeviceChannel.NONE,
            available = false,
            message = "没有可用的控制通道",
            activationHint = buildString {
                ShizukuGuidance.activationHint(state)?.let(::append)
                accessibilityStatus?.activationHint?.let {
                    if (isNotEmpty()) {
                        append('\n')
                    }
                    append(it)
                }
            }.takeIf { it.isNotEmpty() },
            shizukuState = state,
            screenSize = shizukuStatus?.screenSize,
        )
    }

    override suspend fun launchApp(packageName: String): ActionResult =
        if (shizukuReady()) {
            shizuku.launchApp(packageName)
        } else {
            accessibility.launchApp(packageName)
        }

    override suspend fun observe(): Observation {
        val useShizuku = shizukuReady()
        val observation = if (useShizuku) shizuku.observe() else accessibility.observe()
        rememberObservationSource(useShizuku, observation.error == null)
        return observation
    }

    override suspend fun dumpUi(reason: String?): Observation {
        val useShizuku = shizukuReady()
        val observation = if (useShizuku) {
            shizuku.dumpUi(reason)
        } else {
            accessibility.dumpUi(reason)
        }
        rememberObservationSource(useShizuku, observation.error == null)
        return observation
    }

    override suspend fun tap(
        nodeId: String?,
        x: Int?,
        y: Int?,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
    ): ActionResult {
        if (nodeId == null) {
            if (x == null || y == null) {
                return failure("需要节点 ID 或坐标")
            }
            if (!shizukuReady()) {
                return failure("坐标点击需要 Shizuku 通道，请先激活 Shizuku")
            }
            return shizuku.tap(
                nodeId = null,
                x = x,
                y = y,
                expectedText = expectedText,
                expectedResourceId = expectedResourceId,
                expectedBounds = expectedBounds,
            )
        }

        return when (lastObservationChannel) {
            null -> failure("请先读取界面后再点击")
            DeviceChannel.SHIZUKU -> {
                if (shizukuReady()) {
                    shizuku.tap(nodeId, null, null, expectedText, expectedResourceId, expectedBounds)
                } else {
                    failure("界面来源通道已不可用，请重新读取界面")
                }
            }

            DeviceChannel.ACCESSIBILITY -> {
                if (accessibility.status().available) {
                    accessibility.tap(nodeId, null, null, expectedText, expectedResourceId, expectedBounds)
                } else {
                    failure("界面来源通道已不可用，请重新读取界面")
                }
            }

            DeviceChannel.NONE -> failure("界面来源通道已不可用，请重新读取界面")
        }
    }

    override suspend fun setText(nodeId: String, text: String, submit: Boolean): ActionResult =
        if (accessibility.status().available) {
            accessibility.setText(nodeId, text, submit)
        } else {
            failure("文本输入需要无障碍通道，请先启用无障碍服务")
        }

    override suspend fun pressKey(key: Key, count: Int): ActionResult =
        if (shizukuReady()) {
            shizuku.pressKey(key, count)
        } else {
            accessibility.pressKey(key, count)
        }

    override suspend fun swipe(direction: SwipeDirection, durationMs: Long): ActionResult =
        if (shizukuReady()) {
            shizuku.swipe(direction, durationMs)
        } else {
            failure("滑动需要 Shizuku 通道，请先激活 Shizuku")
        }

    override suspend fun screenshot(reason: String): Screenshot =
        if (shizukuReady()) {
            shizuku.screenshot(reason)
        } else {
            Screenshot(bytes = null, isBlack = true, error = "截图需要 Shizuku 通道，请先激活 Shizuku")
        }

    override suspend fun mediaState(): MediaState =
        if (shizukuReady()) {
            shizuku.mediaState()
        } else {
            MediaState(playbackState = PlaybackState.UNKNOWN)
        }

    override suspend fun waitFor(ms: Long) {
        shizuku.waitFor(ms)
    }

    private fun shizukuReady(): Boolean =
        shizukuStateProvider().isReady() && shizuku.status().available

    private fun rememberObservationSource(useShizuku: Boolean, success: Boolean) {
        lastObservationChannel = when {
            !success -> null
            useShizuku -> DeviceChannel.SHIZUKU
            else -> DeviceChannel.ACCESSIBILITY
        }
    }

    private fun failure(message: String): ActionResult = ActionResult(success = false, error = message)
}
