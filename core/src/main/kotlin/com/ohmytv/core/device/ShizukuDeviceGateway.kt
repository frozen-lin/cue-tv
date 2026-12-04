package com.ohmytv.core.device

import com.ohmytv.core.device.shell.ForegroundPackageParser
import com.ohmytv.core.device.shell.ScreenSizeParser
import com.ohmytv.core.device.shell.ShellCommandTemplates
import com.ohmytv.core.device.shell.ShellFailure
import com.ohmytv.core.device.shell.ShellResult
import com.ohmytv.core.device.shell.ShellRunner
import com.ohmytv.protocol.DeviceLimits
import kotlinx.coroutines.delay

private const val COMMAND_TIMEOUT_MS: Long = 10_000L
private const val SCREEN_SIZE_TIMEOUT_MS: Long = 5_000L
private const val MAX_SCREENSHOT_BYTES: Int = DeviceLimits.MAX_SCREENSHOT_BYTES
private val PNG_MAGIC = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

/**
 * 基于 Shizuku shell 的控制通道。
 *
 * 只使用固定 argv 模板；所有命令串行执行，异常映射为结构化错误。
 * 文本输入不在此通道实现，由复合网关路由到无障碍 `ACTION_SET_TEXT`。
 */
class ShizukuDeviceGateway(
    private val stateProvider: () -> ShizukuState,
    private val shell: ShellRunner,
    private val screenSizeProvider: suspend () -> ScreenSize?,
    private val targetPackage: String? = null,
    /** 受保护的本应用包名；命中时拒绝观测和操作该界面。 */
    /** 本机应用包名集合；命中时禁止远程读取与操作。 */
    private val protectedPackagesProvider: () -> Set<String> = { emptySet() },
    private val volumeReader: () -> Int? = { null },
    private val blackScreenDetector: (ByteArray) -> Boolean = { false },
    private val clock: () -> Long = { System.currentTimeMillis() },
) : DeviceGateway {

    @Volatile
    private var cachedScreenSize: ScreenSize? = null

    @Volatile
    private var lastObservedPackage: String? = null

    /** 刷新并缓存屏幕尺寸；坐标点击和滑动依赖该值。 */
    suspend fun refreshScreenSize(): ScreenSize? {
        val result = shell.run(ShellCommandTemplates.screenSize(), SCREEN_SIZE_TIMEOUT_MS)
        if (result.success) {
            ScreenSizeParser.parse(result.stdoutText())?.let { cachedScreenSize = it }
        }
        cachedScreenSize = cachedScreenSize ?: screenSizeProvider()
        return cachedScreenSize
    }

    override fun status(): DeviceStatus {
        val state = stateProvider()
        val ready = state.isReady()
        return DeviceStatus(
            channel = if (ready) DeviceChannel.SHIZUKU else DeviceChannel.NONE,
            available = ready,
            capabilities = if (ready) READY_CAPABILITIES else DeviceCapabilities(),
            message = if (ready) {
                "Shizuku 通道已就绪"
            } else {
                "Shizuku 未就绪：${ShizukuGuidance.label(state)}"
            },
            activationHint = ShizukuGuidance.activationHint(state),
            shizukuState = state,
            screenSize = cachedScreenSize,
        )
    }

    override suspend fun launchApp(packageName: String): ActionResult {
        readyError()?.let { return failure(it) }
        if (!ShellCommandTemplates.isValidPackageName(packageName)) {
            return failure("包名格式不正确")
        }
        val monkey = shell.run(ShellCommandTemplates.launchApp(packageName), COMMAND_TIMEOUT_MS)
        if (monkey.success && monkey.stdoutText().contains("Events injected")) {
            lastObservedPackage = packageName
            return success()
        }
        val fallback = shell.run(ShellCommandTemplates.startActivity(packageName), COMMAND_TIMEOUT_MS)
        val output = fallback.stdoutText()
        if (fallback.success && (output.contains("Status: ok") || output.contains("Activity:"))) {
            lastObservedPackage = packageName
            return success()
        }
        val reason = when {
            fallback.failure != null -> fallback.toFailureMessage()
            monkey.failure != null -> monkey.toFailureMessage()
            else -> "未找到可启动的界面"
        }
        return failure("启动应用失败：$reason")
    }

    override suspend fun observe(): Observation = dumpUi()

    /**
     * 用 dumpsys 读取前台包名：比完整 UI dump 快，
     * 也不受受保护界面限制（只返回包名，不含界面内容）。
     */
    override suspend fun foregroundPackage(): String? {
        readyError()?.let { return lastObservedPackage }
        val result = shell.run(ShellCommandTemplates.foregroundPackage(), COMMAND_TIMEOUT_MS)
        if (!result.success) {
            return lastObservedPackage
        }
        val parsed = ForegroundPackageParser.parse(result.stdoutText())
        // 解析成功就更新回退值，避免回退到已经过期的旧包名。
        parsed?.let { lastObservedPackage = it }
        return parsed ?: lastObservedPackage
    }

    override suspend fun dumpUi(reason: String?): Observation {
        readyError()?.let { return Observation(timestampMs = clock(), error = it) }
        var lastError: String? = null
        repeat(2) {
            val dump = shell.run(ShellCommandTemplates.dumpUiToFile(), COMMAND_TIMEOUT_MS)
            if (dump.success) {
                val read = shell.run(ShellCommandTemplates.readUiDump(), COMMAND_TIMEOUT_MS)
                if (read.success && read.stdout.isNotEmpty()) {
                    val observation = UiAutomatorDumpParser.parse(read.stdout, clock())
                    observation.packageName?.let { lastObservedPackage = it }
                    if (isProtected(observation.packageName)) {
                        cleanupUiDump()
                        return Observation(
                            packageName = observation.packageName,
                            timestampMs = clock(),
                            error = "不允许读取本机应用界面",
                        )
                    }
                    if (observation.error == null ||
                        observation.error == UiObservationErrors.NO_ACCESSIBLE_NODES
                    ) {
                        // 自绘界面能成功 dump 但没有任何可读节点，原样返回，
                        // 让上层区分“观测不到”和真正的读取失败。
                        cleanupUiDump()
                        return observation
                    }
                    lastError = observation.error
                } else {
                    lastError = if (read.failure != null) {
                        read.toFailureMessage()
                    } else {
                        "读取 UI 树失败"
                    }
                }
            } else {
                lastError = if (dump.failure != null) dump.toFailureMessage() else "UI dump 失败"
            }
            cleanupUiDump()
        }
        return Observation(
            timestampMs = clock(),
            error = "无法读取当前界面：${lastError ?: "未知错误"}",
        )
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
        readyError()?.let { return failure(it) }
        if (isProtected(lastObservedPackage)) {
            return failure("不允许操作本机应用界面，请在电视上手动操作")
        }
        if (nodeId == null) {
            if (x == null || y == null) {
                return failure("需要节点 ID 或坐标")
            }
            return tapAt(x, y)
        }
        val observation = dumpUi()
        observation.error?.let { return failure(it) }
        val node = observation.nodes.firstOrNull { it.nodeId == nodeId }
            ?: return failure("节点不存在，请刷新界面后重试")
        if (!matchesExpectation(node, expectedText, expectedResourceId, expectedBounds)) {
            return failure("界面已变化，请刷新后重试")
        }
        val centerX = (node.bounds.left.toLong() + node.bounds.right) / 2
        val centerY = (node.bounds.top.toLong() + node.bounds.bottom) / 2
        return tapAt(centerX.toInt(), centerY.toInt())
    }

    override suspend fun setText(
        nodeId: String,
        text: String,
        submit: Boolean,
        expectedText: String?,
        expectedResourceId: String?,
        expectedBounds: Bounds?,
    ): ActionResult = ActionResult(
        success = false,
        error = "Shizuku 通道不支持文本输入，请启用无障碍服务",
        unsupported = true,
        reason = "text_input_requires_accessibility",
    )

    override suspend fun pressKey(key: Key, count: Int): ActionResult {
        readyError()?.let { return failure(it) }
        val command = runCatching { ShellCommandTemplates.keyEvent(key, count) }
            .getOrElse { return failure(it.message ?: "按键参数不合法") }
        return shell.run(command, COMMAND_TIMEOUT_MS).toActionResult()
    }

    override suspend fun swipe(direction: SwipeDirection, durationMs: Long): ActionResult {
        readyError()?.let { return failure(it) }
        val screen = ensureScreenSize() ?: return failure("无法获取屏幕尺寸")
        val centerX = screen.width / 2
        val centerY = screen.height / 2
        val deltaX = screen.width / 4
        val deltaY = screen.height / 4
        val (fromX, fromY, toX, toY) = when (direction) {
            SwipeDirection.UP ->
                SwipeCoords(centerX, centerY + deltaY, centerX, centerY - deltaY)

            SwipeDirection.DOWN ->
                SwipeCoords(centerX, centerY - deltaY, centerX, centerY + deltaY)

            SwipeDirection.LEFT ->
                SwipeCoords(centerX + deltaX, centerY, centerX - deltaX, centerY)

            SwipeDirection.RIGHT ->
                SwipeCoords(centerX - deltaX, centerY, centerX + deltaX, centerY)
        }
        val command = runCatching {
            ShellCommandTemplates.swipe(fromX, fromY, toX, toY, durationMs)
        }.getOrElse { return failure(it.message ?: "滑动参数不合法") }
        return shell.run(command, COMMAND_TIMEOUT_MS).toActionResult()
    }

    override suspend fun screenshot(reason: String): Screenshot {
        readyError()?.let { return Screenshot(bytes = null, isBlack = true, error = it) }
        val capture = shell.run(ShellCommandTemplates.screenshotToFile(), COMMAND_TIMEOUT_MS)
        if (!capture.success) {
            cleanupScreenshot()
            return Screenshot(
                bytes = null,
                isBlack = true,
                error = if (capture.failure != null) capture.toFailureMessage() else "截图失败",
            )
        }
        val read = shell.run(
            ShellCommandTemplates.readScreenshot(),
            COMMAND_TIMEOUT_MS,
            MAX_SCREENSHOT_BYTES,
        )
        cleanupScreenshot()
        if (!read.success) {
            return Screenshot(
                bytes = null,
                isBlack = true,
                error = if (read.failure == ShellFailure.OUTPUT_LIMIT) {
                    "截图过大，已超过传输上限"
                } else {
                    read.toFailureMessage()
                },
            )
        }
        if (read.stdout.size < PNG_MAGIC.size || !hasPngMagic(read.stdout)) {
            return Screenshot(bytes = null, isBlack = true, error = "截图数据不是有效的 PNG")
        }
        return Screenshot(
            bytes = read.stdout,
            isBlack = blackScreenDetector(read.stdout),
        )
    }

    private fun isProtected(packageName: String?): Boolean =
        packageName != null && packageName in protectedPackagesProvider()

    override suspend fun mediaState(): MediaState {
        val volume = volumeReader()
        if (!stateProvider().isReady()) {
            return MediaState(playbackState = PlaybackState.UNKNOWN, volume = volume)
        }
        val result = shell.run(ShellCommandTemplates.mediaSessionDump(), COMMAND_TIMEOUT_MS)
        val state = if (result.success) {
            MediaSessionDumpParser.parse(result.stdoutText(), targetPackage)
        } else {
            MediaState(playbackState = PlaybackState.UNKNOWN)
        }
        return state.copy(volume = volume)
    }

    override suspend fun waitFor(ms: Long) {
        delay(ms.coerceIn(0L, 10_000L))
    }

    private fun readyError(): String? {
        val state = stateProvider()
        if (state.isReady()) {
            return null
        }
        val hint = ShizukuGuidance.activationHint(state)
        return "Shizuku 未就绪（${ShizukuGuidance.label(state)}）。${hint.orEmpty()}"
    }

    private suspend fun ensureScreenSize(): ScreenSize? =
        cachedScreenSize ?: refreshScreenSize() ?: screenSizeProvider()

    private suspend fun tapAt(x: Int, y: Int): ActionResult {
        val screen = ensureScreenSize()
        if (screen == null) {
            return failure("无法获取屏幕尺寸")
        }
        if (x !in 0 until screen.width || y !in 0 until screen.height) {
            return failure("坐标超出屏幕范围")
        }
        val command = runCatching { ShellCommandTemplates.tap(x, y) }
            .getOrElse { return failure(it.message ?: "坐标不合法") }
        return shell.run(command, COMMAND_TIMEOUT_MS).toActionResult()
    }

    private suspend fun cleanupUiDump() {
        shell.run(ShellCommandTemplates.removeUiDump(), COMMAND_TIMEOUT_MS)
    }

    private suspend fun cleanupScreenshot() {
        shell.run(ShellCommandTemplates.removeScreenshot(), COMMAND_TIMEOUT_MS)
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
        if (expectedText != null && node.text != expectedText && node.contentDescription != expectedText) {
            return false
        }
        if (expectedBounds != null && !boundsMatch(node.bounds, expectedBounds)) {
            return false
        }
        return true
    }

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

    private fun hasPngMagic(bytes: ByteArray): Boolean =
        PNG_MAGIC.indices.all { bytes[it] == PNG_MAGIC[it] }

    private fun ShellResult.toActionResult(): ActionResult =
        if (success) {
            success()
        } else {
            failure(toFailureMessage())
        }

    private fun ShellResult.toFailureMessage(): String = when (failure) {
        ShellFailure.NOT_RUNNING -> "Shizuku 未运行，请重新激活"
        ShellFailure.UNAUTHORIZED -> "Shizuku 未授权，请在电视上授权"
        ShellFailure.BINDER_DEAD -> "Shizuku 连接已断开，请重新激活"
        ShellFailure.TIMEOUT -> "Shizuku 命令执行超时"
        ShellFailure.OUTPUT_LIMIT -> "Shizuku 输出过大"
        ShellFailure.IO -> "Shizuku 命令 IO 失败"
        ShellFailure.UNKNOWN, null -> "Shizuku 命令执行失败"
    }

    private fun success(): ActionResult = ActionResult(success = true)

    private fun failure(message: String): ActionResult = ActionResult(success = false, error = message)

    private data class SwipeCoords(
        val fromX: Int,
        val fromY: Int,
        val toX: Int,
        val toY: Int,
    )

    private companion object {
        val READY_CAPABILITIES: DeviceCapabilities = DeviceCapabilities(
            observe = true,
            tap = true,
            setText = false,
            pressKey = true,
            launchApp = true,
            screenshot = true,
            mediaState = true,
            dumpUi = true,
            swipe = true,
        )
    }
}
