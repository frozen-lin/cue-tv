package com.ohmytv.core.device

/**
 * 组合 Shizuku 与无障碍通道。
 *
 * 路由规则从 [status] 的 `DeviceCapabilities` 与 `accessibilityAvailable` 派生：
 * - 观测优先使用无障碍通道，失败时回退 Shizuku 的 UI dump；
 * - 点击使用调用方提供的观测快照校验 nodeId，并路由到快照的来源通道；
 * - 文本输入、返回/主页、启动应用、滑动和坐标点击优先无障碍通道；
 * - 方向键、截图和媒体状态由 Shizuku 承担；
 * - 通道不可用时降级，并给出明确的激活引导。
 */
class CompositeDeviceGateway(
    private val shizuku: DeviceGateway,
    private val accessibility: DeviceGateway,
    private val shizukuStateProvider: () -> ShizukuState,
    /** 受保护的本应用包名；命中时禁止任何操作、截图和敏感观测。 */
    /** 本机应用包名集合；命中时禁止远程读取与操作。 */
    private val protectedPackagesProvider: () -> Set<String> = { emptySet() },
    /** 媒体音量控制；为 null 时 setVolume 返回不支持。 */
    private val volumeController: VolumeController? = null,
) : DeviceGateway {

    @Volatile
    private var lastObservedPackage: String? = null

    @Volatile
    private var lastObservation: Observation? = null

    override fun status(): DeviceStatus {
        val state = shizukuStateProvider()
        val shizukuStatus = runCatching { shizuku.status() }.getOrNull()
        val accessibilityStatus = runCatching { accessibility.status() }.getOrNull()
        val shizukuAvailable = state.isReady() && shizukuStatus?.available == true
        val accessibilityAvailable = accessibilityStatus?.available == true

        if (shizukuAvailable) {
            return DeviceStatus(
                channel = DeviceChannel.SHIZUKU,
                available = true,
                accessibilityAvailable = accessibilityAvailable,
                capabilities = DeviceCapabilities(
                    observe = true,
                    tap = true,
                    setText = accessibilityAvailable,
                    pressKey = true,
                    launchApp = true,
                    screenshot = true,
                    mediaState = true,
                    dumpUi = true,
                    swipe = true,
                ),
                message = if (accessibilityAvailable) {
                    "Shizuku 通道已就绪，观测与文本输入优先使用无障碍通道"
                } else {
                    "Shizuku 通道已就绪；无障碍未启用，暂不支持文本输入"
                },
                shizukuState = state,
                screenSize = shizukuStatus?.screenSize,
            )
        }

        if (accessibilityAvailable) {
            val capabilities = accessibilityStatus?.capabilities ?: DeviceCapabilities()
            return DeviceStatus(
                channel = DeviceChannel.ACCESSIBILITY,
                available = true,
                accessibilityAvailable = true,
                capabilities = DeviceCapabilities(
                    observe = capabilities.observe,
                    tap = capabilities.tap,
                    setText = capabilities.setText,
                    pressKey = capabilities.pressKey,
                    launchApp = capabilities.launchApp,
                    screenshot = false,
                    mediaState = false,
                    dumpUi = capabilities.observe,
                    swipe = capabilities.swipe,
                ),
                message = "Shizuku 未就绪（${ShizukuGuidance.label(state)}），已降级为无障碍通道",
                activationHint = ShizukuGuidance.activationHint(state)
                    ?: accessibilityStatus?.activationHint,
                shizukuState = state,
                screenSize = accessibilityStatus?.screenSize ?: shizukuStatus?.screenSize,
            )
        }

        return DeviceStatus(
            channel = DeviceChannel.NONE,
            available = false,
            accessibilityAvailable = false,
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

    override suspend fun launchApp(packageName: String): ActionResult {
        val result = when (route(RoutedAction.LAUNCH_APP)) {
            DeviceChannel.ACCESSIBILITY -> accessibility.launchApp(packageName)
            DeviceChannel.SHIZUKU -> shizuku.launchApp(packageName)
            DeviceChannel.NONE -> failure("启动应用需要无障碍或 Shizuku 通道", unsupported = true)
            null -> failure("启动应用需要无障碍或 Shizuku 通道", unsupported = true)
        }
        // 启动成功后前台已切走；不刷新会让后续动作误判为本机受保护界面。
        if (result.success) {
            lastObservedPackage = packageName
        }
        return result
    }

    override suspend fun observe(): Observation = observeWithFallback(dump = false)

    override suspend fun dumpUi(reason: String?): Observation =
        observeWithFallback(dump = true, reason = reason)

    /**
     * 无障碍读树在进程内完成，耗时远低于 Shizuku 的 uiautomator dump；
     * 只有它不可用、读取失败或显式 dump 被截断时才回退 Shizuku，
     * 受保护界面直接返回错误，不触发回退。
     */
    private suspend fun observeWithFallback(dump: Boolean, reason: String? = null): Observation {
        val status = status()
        val accessibilityUsable = status.accessibilityAvailable && status.capabilities.observe
        val shizukuUsable = status.channel == DeviceChannel.SHIZUKU && status.capabilities.observe

        if (accessibilityUsable) {
            val observation = if (dump) accessibility.dumpUi(reason) else accessibility.observe()
            val usable = observation.error == null && (!dump || !observation.truncated)
            if (usable || isProtected(observation.packageName)) {
                return finishObservation(useShizuku = false, observation)
            }
            if (shizukuUsable) {
                val fallback = if (dump) shizuku.dumpUi(reason) else shizuku.observe()
                if (fallback.error == null) {
                    return finishObservation(useShizuku = true, fallback)
                }
                // 两条通道都失败时保留双方错误；只回传回退通道会掩盖真实原因。
                val primaryError = observation.error ?: "UI dump 被截断"
                val merged = observation.copy(
                    error = "无障碍读取失败：$primaryError；" +
                        "Shizuku 回退失败：${fallback.error}",
                )
                return finishObservation(useShizuku = false, merged)
            }
            return finishObservation(useShizuku = false, observation)
        }
        if (shizukuUsable) {
            val observation = if (dump) shizuku.dumpUi(reason) else shizuku.observe()
            return finishObservation(useShizuku = true, observation)
        }
        val observation = if (dump) accessibility.dumpUi(reason) else accessibility.observe()
        return finishObservation(useShizuku = false, observation)
    }

    private fun finishObservation(useShizuku: Boolean, observation: Observation): Observation {
        val guarded = guardObservation(observation)
        // 来源写入快照，点击时用它校验并路由，不再依赖单独的通道字段。
        val sourced = if (guarded.error == null) {
            guarded.copy(
                source = if (useShizuku) DeviceChannel.SHIZUKU else DeviceChannel.ACCESSIBILITY,
            )
        } else {
            guarded
        }
        lastObservation = sourced.takeIf { it.error == null }
        return sourced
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
        protectedFailure()?.let { return it }
        if (nodeId == null) {
            if (x == null || y == null) {
                return failure("需要节点 ID 或坐标")
            }
            return when (route(RoutedAction.TAP_COORDINATE)) {
                DeviceChannel.ACCESSIBILITY -> accessibility.tap(
                    nodeId = null,
                    x = x,
                    y = y,
                    expectedText = expectedText,
                    expectedResourceId = expectedResourceId,
                    expectedBounds = expectedBounds,
                )

                DeviceChannel.SHIZUKU -> shizuku.tap(
                    nodeId = null,
                    x = x,
                    y = y,
                    expectedText = expectedText,
                    expectedResourceId = expectedResourceId,
                    expectedBounds = expectedBounds,
                )

                null -> failure("坐标点击需要无障碍或 Shizuku 通道", unsupported = true)
                DeviceChannel.NONE -> failure("坐标点击需要无障碍或 Shizuku 通道", unsupported = true)
            }
        }

        // nodeId 只对调用方提供的观测快照有效；未提供时回退最近一次观测（直控兼容）。
        val observation = expectedObservation ?: lastObservation
            ?: return failure("请先读取界面后再点击")
        if (observation.flattenNodes().none { it.nodeId == nodeId }) {
            return failure("节点已过期，请重新读取界面")
        }
        val source = observation.source
            ?: return failure("请先读取界面后再点击")
        return when (source) {
            DeviceChannel.ACCESSIBILITY -> {
                if (status().accessibilityAvailable) {
                    accessibility.tap(nodeId, null, null, expectedText, expectedResourceId, expectedBounds)
                } else {
                    failure("界面来源通道已不可用，请重新读取界面")
                }
            }

            DeviceChannel.SHIZUKU -> {
                if (status().channel == DeviceChannel.SHIZUKU) {
                    shizuku.tap(nodeId, null, null, expectedText, expectedResourceId, expectedBounds)
                } else {
                    failure("界面来源通道已不可用，请重新读取界面")
                }
            }

            DeviceChannel.NONE -> failure("界面来源通道已不可用，请重新读取界面")
        }
    }

    override suspend fun setText(
        nodeId: String,
        text: String,
        submit: Boolean,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
    ): ActionResult {
        protectedFailure()?.let { return it }
        val status = status()
        if (!status.accessibilityAvailable || !status.capabilities.setText) {
            return failure("文本输入需要无障碍通道，请先启用无障碍服务", unsupported = true)
        }
        // 节点路径可能来自 Shizuku 观测；写入前必须用无障碍通道重新观测并校验，
        // 避免把文本写到已变化的错误节点。
        val fresh = accessibility.observe()
        if (fresh.error != null) {
            return failure("无法重新读取界面：${fresh.error}")
        }
        val node = fresh.flattenNodes().firstOrNull { it.nodeId == nodeId }
            ?: return failure("节点已变化，请重新观察界面")
        if (!matchesExpectation(node, expectedText, expectedResourceId, expectedBounds)) {
            return failure("节点已变化，请重新观察界面")
        }
        val typed = accessibility.setText(nodeId, text, false)
        if (!typed.success || !submit) {
            return typed
        }
        // submit=true 必须真正提交；没有可用按键通道时返回明确错误，不能静默成功。
        val submitResult = when {
            status.channel == DeviceChannel.SHIZUKU -> shizuku.pressKey(Key.DPAD_CENTER, 1)
            status.accessibilityAvailable -> accessibility.pressKey(Key.DPAD_CENTER, 1)
            else -> ActionResult(success = false, error = "当前通道不支持确认键")
        }
        return if (submitResult.success) {
            ActionResult(success = true)
        } else {
            failure(
                "已输入文本，但无法提交：${submitResult.error ?: "当前通道不支持确认键"}",
            )
        }
    }

    override suspend fun pressKey(key: Key, count: Int): ActionResult {
        protectedFailure()?.let { return it }
        val status = status()
        if (!status.capabilities.pressKey) {
            return failure("当前通道不支持按键", unsupported = true)
        }
        // BACK/HOME 是无障碍原生全局动作，进程内执行，比 Shizuku 注入按键快。
        if ((key == Key.BACK || key == Key.HOME) && status.accessibilityAvailable) {
            return accessibility.pressKey(key, count)
        }
        return if (status.channel == DeviceChannel.SHIZUKU) {
            shizuku.pressKey(key, count)
        } else {
            accessibility.pressKey(key, count)
        }
    }

    override suspend fun swipe(direction: SwipeDirection, durationMs: Long): ActionResult {
        protectedFailure()?.let { return it }
        return when (route(RoutedAction.SWIPE)) {
            DeviceChannel.ACCESSIBILITY -> accessibility.swipe(direction, durationMs)
            DeviceChannel.SHIZUKU -> shizuku.swipe(direction, durationMs)
            DeviceChannel.NONE -> failure("滑动需要无障碍或 Shizuku 通道", unsupported = true)
            null -> failure("滑动需要无障碍或 Shizuku 通道", unsupported = true)
        }
    }

    override suspend fun screenshot(reason: String): Screenshot {
        protectedFailure()?.let { return Screenshot(bytes = null, isBlack = true, error = it.error) }
        val status = status()
        return if (status.channel == DeviceChannel.SHIZUKU && status.capabilities.screenshot) {
            shizuku.screenshot(reason)
        } else {
            Screenshot(bytes = null, isBlack = true, error = "截图需要 Shizuku 通道，请先激活 Shizuku")
        }
    }

    override suspend fun mediaState(): MediaState {
        val status = status()
        return if (status.channel == DeviceChannel.SHIZUKU && status.capabilities.mediaState) {
            shizuku.mediaState()
        } else {
            MediaState(playbackState = PlaybackState.UNKNOWN)
        }
    }

    override suspend fun waitFor(ms: Long) {
        shizuku.waitFor(ms)
    }

    /** 需要“无障碍优先、Shizuku 兜底”路由的动作。 */
    private enum class RoutedAction {
        LAUNCH_APP,
        SWIPE,
        TAP_COORDINATE,
    }

    /**
     * 从 [status] 的能力位派生通道：能力不可用返回 null；
     * 无障碍可用时优先无障碍，否则交给 Shizuku。
     */
    private fun route(action: RoutedAction): DeviceChannel? {
        val status = status()
        val capability = when (action) {
            RoutedAction.LAUNCH_APP -> status.capabilities.launchApp
            RoutedAction.SWIPE -> status.capabilities.swipe
            RoutedAction.TAP_COORDINATE -> status.capabilities.tap
        }
        return when {
            !capability -> null
            status.accessibilityAvailable -> DeviceChannel.ACCESSIBILITY
            else -> DeviceChannel.SHIZUKU
        }
    }

    /** 受保护界面不返回任何节点内容，只返回结构化错误。 */
    private fun guardObservation(observation: Observation): Observation {
        // 记下前台包名，受保护界面也要记，否则本机界面上的动作会失去拦截。
        observation.packageName?.let { lastObservedPackage = it }
        return if (isProtected(observation.packageName)) {
            Observation(
                packageName = observation.packageName,
                timestampMs = observation.timestampMs,
                error = PROTECTED_MESSAGE,
            )
        } else {
            observation
        }
    }

    private fun isProtected(packageName: String?): Boolean {
        val protected = protectedPackagesProvider()
        if (protected.isEmpty()) {
            return false
        }
        return packageName != null && packageName in protected
    }

    /** 当前前台包受保护时，所有动作统一返回结构化错误。 */
    private fun protectedFailure(): ActionResult? =
        if (isProtected(lastObservedPackage)) {
            ActionResult(success = false, error = PROTECTED_MESSAGE)
        } else {
            null
        }

    private fun matchesExpectation(
        node: UiNode,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
    ): Boolean {
        if (expectedResourceId != null && node.resourceId != expectedResourceId) {
            return false
        }
        if (expectedText != null &&
            node.displayText() != expectedText &&
            node.contentDescription?.trim() != expectedText
        ) {
            return false
        }
        if (expectedBounds != null && !boundsMatch(node.bounds, expectedBounds)) {
            return false
        }
        return true
    }

    /** 允许焦点动画造成的小幅漂移；中心必须落在新区域内且至少重叠一半。 */
    private fun boundsMatch(actual: Bounds, expected: Bounds): Boolean {
        val expectedWidth = expected.right - expected.left
        val expectedHeight = expected.bottom - expected.top
        if (expectedWidth <= 0 || expectedHeight <= 0) {
            return false
        }
        val centerX = (expected.left.toLong() + expected.right) / 2
        val centerY = (expected.top.toLong() + expected.bottom) / 2
        if (centerX !in actual.left.toLong() until actual.right ||
            centerY !in actual.top.toLong() until actual.bottom
        ) {
            return false
        }
        val overlapWidth = minOf(actual.right, expected.right) - maxOf(actual.left, expected.left)
        val overlapHeight = minOf(actual.bottom, expected.bottom) - maxOf(actual.top, expected.top)
        if (overlapWidth <= 0 || overlapHeight <= 0) {
            return false
        }
        val overlap = overlapWidth.toLong() * overlapHeight
        val expectedArea = expectedWidth.toLong() * expectedHeight
        return overlap * 2 >= expectedArea
    }

    override suspend fun foregroundPackage(): String? {
        // 前台包名只是校验用的元数据，优先走轻量通道，避免额外一次完整 UI dump。
        val fromShizuku = runCatching { shizuku.foregroundPackage() }.getOrNull()
        if (fromShizuku != null) {
            return fromShizuku
        }
        return runCatching { accessibility.foregroundPackage() }.getOrNull()
            ?: lastObservedPackage
    }

    override suspend fun setVolume(level: Int): ActionResult {
        val controller = volumeController
            ?: return failure("当前控制通道不支持精确设置音量", unsupported = true)
        return controller.setVolume(level)
    }

    private fun failure(message: String, unsupported: Boolean = false): ActionResult =
        ActionResult(success = false, error = message, unsupported = unsupported, reason = message)

    private companion object {
        const val PROTECTED_MESSAGE: String =
            "当前前台是本机应用，不允许远程读取或操作；请先启动目标应用"
    }
}
