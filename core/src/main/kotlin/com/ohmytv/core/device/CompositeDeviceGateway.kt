package com.ohmytv.core.device

/**
 * 组合 Shizuku 与无障碍通道。
 *
 * 路由规则：
 * - 观测优先使用无障碍通道，失败时回退 Shizuku 的 UI dump；
 * - 点击必须路由到最近一次观测的来源通道，跨通道旧 nodeId 直接拒绝；
 * - 文本输入、返回/主页、启动应用、滑动和坐标点击优先无障碍通道；
 * - 方向键、截图和媒体状态由 Shizuku 承担；
 * - 通道不可用时降级，并给出明确的激活引导。
 */
class CompositeDeviceGateway(
    private val shizuku: DeviceGateway,
    private val accessibility: DeviceGateway,
    private val shizukuStateProvider: () -> ShizukuState,
    /** 受保护的本应用包名；命中时禁止任何操作、截图和敏感观测。 */
    private val protectedPackageProvider: () -> String? = { null },
) : DeviceGateway {

    @Volatile
    private var lastObservationChannel: DeviceChannel? = null

    @Volatile
    private var lastObservedPackage: String? = null

    @Volatile
    private var lastObservation: Observation? = null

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
                    "Shizuku 通道已就绪，观测与文本输入优先使用无障碍通道"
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
                    swipe = capabilities.swipe,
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
        if (accessibilityReady()) {
            accessibility.launchApp(packageName)
        } else {
            shizuku.launchApp(packageName)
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
        if (accessibilityReady()) {
            val observation = if (dump) accessibility.dumpUi(reason) else accessibility.observe()
            val usable = observation.error == null && (!dump || !observation.truncated)
            if (usable || isProtected(observation.packageName)) {
                return finishObservation(useShizuku = false, observation)
            }
            if (shizukuReady()) {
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
        if (shizukuReady()) {
            val observation = if (dump) shizuku.dumpUi(reason) else shizuku.observe()
            return finishObservation(useShizuku = true, observation)
        }
        val observation = if (dump) accessibility.dumpUi(reason) else accessibility.observe()
        return finishObservation(useShizuku = false, observation)
    }

    private fun finishObservation(useShizuku: Boolean, observation: Observation): Observation {
        val guarded = guardObservation(observation)
        rememberObservationSource(useShizuku, guarded.error == null)
        lastObservation = guarded.takeIf { it.error == null }
        return guarded
    }

    private fun accessibilityReady(): Boolean = runCatching {
        accessibility.status().let { it.available && it.capabilities.observe }
    }.getOrDefault(false)

    override suspend fun tap(
        nodeId: String?,
        x: Int?,
        y: Int?,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
    ): ActionResult {
        protectedFailure()?.let { return it }
        if (nodeId == null) {
            if (x == null || y == null) {
                return failure("需要节点 ID 或坐标")
            }
            return when {
                accessibilityReady() -> accessibility.tap(
                    nodeId = null,
                    x = x,
                    y = y,
                    expectedText = expectedText,
                    expectedResourceId = expectedResourceId,
                    expectedBounds = expectedBounds,
                )

                shizukuReady() -> shizuku.tap(
                    nodeId = null,
                    x = x,
                    y = y,
                    expectedText = expectedText,
                    expectedResourceId = expectedResourceId,
                    expectedBounds = expectedBounds,
                )

                else -> failure("坐标点击需要无障碍或 Shizuku 通道")
            }
        }

        // nodeId 只对最近一次成功观测有效；跨通道或过期的路径不能交给任一通道盲点。
        val observation = lastObservation
            ?: return failure("请先读取界面后再点击")
        if (observation.flattenNodes().none { it.nodeId == nodeId }) {
            return failure("节点已过期，请重新读取界面")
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

    override suspend fun setText(
        nodeId: String,
        text: String,
        submit: Boolean,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
    ): ActionResult {
        protectedFailure()?.let { return it }
        if (accessibility.status().available.not()) {
            return failure("文本输入需要无障碍通道，请先启用无障碍服务")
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
            shizukuReady() -> shizuku.pressKey(Key.DPAD_CENTER, 1)
            accessibility.status().available -> accessibility.pressKey(Key.DPAD_CENTER, 1)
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
        // BACK/HOME 是无障碍原生全局动作，进程内执行，比 Shizuku 注入按键快。
        if ((key == Key.BACK || key == Key.HOME) && accessibility.status().available) {
            return accessibility.pressKey(key, count)
        }
        return if (shizukuReady()) {
            shizuku.pressKey(key, count)
        } else {
            accessibility.pressKey(key, count)
        }
    }

    override suspend fun swipe(direction: SwipeDirection, durationMs: Long): ActionResult {
        protectedFailure()?.let { return it }
        return when {
            accessibilityReady() -> accessibility.swipe(direction, durationMs)
            shizukuReady() -> shizuku.swipe(direction, durationMs)
            else -> failure("滑动需要无障碍或 Shizuku 通道")
        }
    }

    override suspend fun screenshot(reason: String): Screenshot {
        protectedFailure()?.let { return Screenshot(bytes = null, isBlack = true, error = it.error) }
        return if (shizukuReady()) {
            shizuku.screenshot(reason)
        } else {
            Screenshot(bytes = null, isBlack = true, error = "截图需要 Shizuku 通道，请先激活 Shizuku")
        }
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
        shizukuStateProvider().isReady() &&
            runCatching { shizuku.status().available }.getOrDefault(false)

    /** 受保护界面不返回任何节点内容，只返回结构化错误。 */
    private fun guardObservation(observation: Observation): Observation {
        if (observation.packageName != null) {
            lastObservedPackage = observation.packageName
        }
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
        val protected = protectedPackageProvider() ?: return false
        return packageName != null && packageName == protected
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

    private fun rememberObservationSource(useShizuku: Boolean, success: Boolean) {
        lastObservationChannel = when {
            !success -> null
            useShizuku -> DeviceChannel.SHIZUKU
            else -> DeviceChannel.ACCESSIBILITY
        }
    }

    private fun failure(message: String): ActionResult = ActionResult(success = false, error = message)

    private companion object {
        const val PROTECTED_MESSAGE: String =
            "不允许读取或操作电视端设置页，请在电视上手动修改配置"
    }
}
