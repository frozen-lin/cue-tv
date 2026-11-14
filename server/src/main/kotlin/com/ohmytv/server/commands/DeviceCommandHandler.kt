package com.ohmytv.server.commands
import com.ohmytv.server.TvAgentConfig

import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.DeviceCapabilities
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.DeviceStatus
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.device.SwipeDirection
import com.ohmytv.core.device.UiNode
import com.ohmytv.protocol.BoundsDto
import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.DeviceActionNames
import com.ohmytv.protocol.DeviceCapabilitiesDto
import com.ohmytv.protocol.DeviceLimits
import com.ohmytv.protocol.DeviceStatusDto
import com.ohmytv.protocol.MediaStateDto
import com.ohmytv.protocol.ObservationDto
import com.ohmytv.protocol.ScreenshotDto
import com.ohmytv.protocol.ServerMessage
import com.ohmytv.protocol.UiNodeDto
import kotlinx.coroutines.CancellationException
import java.util.Base64
import java.util.logging.Level
import java.util.logging.Logger

/** 包名只允许字母数字、下划线和点，且至少包含一个点。 */
private val PACKAGE_NAME_PATTERN = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

private val logger: Logger = Logger.getLogger(DeviceCommandHandler::class.java.name)

/**
 * 把手机发来的设备动作转换为 [DeviceGateway] 调用。
 *
 * 这里是协议边界上的校验层：只接受固定动作和受控参数，
 * 不把任意字符串透传给设备通道。
 */
internal class DeviceCommandHandler(
    private val gateway: DeviceGateway?,
    private val config: TvAgentConfig,
) {
    /** 最近一次成功观测，供直控危险动作分类使用；不包含敏感原文。 */
    @Volatile
    var lastObservation: Observation? = null
        private set

    fun statusDto(): DeviceStatusDto {
        val device = gateway ?: return unavailableStatus(config.targetPackageName, "设备网关未初始化")
        return runCatching { device.status() }
            .onFailure { logger.log(Level.WARNING, "读取设备状态失败", it) }
            .getOrNull()
            ?.toDto(config.targetPackageName)
            ?: unavailableStatus(config.targetPackageName, "设备状态读取失败")
    }

    suspend fun execute(command: ClientMessage.Device): ServerMessage {
        if (command.action == DeviceActionNames.STATUS) {
            return ServerMessage.DeviceStatus(statusDto())
        }
        if (command.action !in DeviceActionNames.ALL) {
            return failure(command.action, "不支持的动作：${command.action}")
        }
        val device = gateway ?: return failure(command.action, "设备网关未初始化")
        return try {
            when (command.action) {
                DeviceActionNames.LAUNCH_APP -> launch(device, command)
                DeviceActionNames.OBSERVE -> observe(device)
                DeviceActionNames.TAP -> tap(device, command)
                DeviceActionNames.SET_TEXT -> setText(device, command)
                DeviceActionNames.PRESS_KEY -> pressKey(device, command)
                DeviceActionNames.SWIPE -> swipe(device, command)
                DeviceActionNames.SCREENSHOT -> screenshot(device, command)
                DeviceActionNames.MEDIA_STATE -> mediaState(device)
                DeviceActionNames.DUMP_UI -> dumpUi(device, command)
                else -> failure(command.action, "不支持的动作：${command.action}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            logger.log(Level.WARNING, "设备操作失败：${command.action}", error)
            failure(command.action, "设备操作失败，请重试")
        }
    }

    private suspend fun launch(device: DeviceGateway, command: ClientMessage.Device): ServerMessage {
        val packageName = command.packageName?.trim().orEmpty()
        if (!PACKAGE_NAME_PATTERN.matches(packageName)) {
            return failure(command.action, "包名格式不正确")
        }
        if (!config.isLaunchAllowed(packageName)) {
            return failure(command.action, "不允许启动该应用")
        }
        return device.launchApp(packageName).toMessage(command.action)
    }

    private suspend fun observe(device: DeviceGateway): ServerMessage {
        val observation = device.observe()
        if (observation.error == null) {
            lastObservation = observation
        }
        return ServerMessage.Observation(observation.toDto())
    }

    private suspend fun tap(device: DeviceGateway, command: ClientMessage.Device): ServerMessage {
        val nodeId = command.nodeId?.trim().orEmpty()
        if (nodeId.isEmpty()) {
            return tapCoordinate(device, command)
        }
        if (nodeId.length > DeviceLimits.MAX_NODE_ID_LENGTH ||
            !DeviceLimits.NODE_ID_PATTERN.matches(nodeId)) {
            return failure(command.action, "节点 ID 格式不正确")
        }
        val expectedText = normalizeExpected(command.expectedText)
        val expectedResourceId = normalizeExpected(command.expectedResourceId)
        if (expectedText != null && expectedText.length > DeviceLimits.MAX_EXPECTED_FIELD_LENGTH) {
            return failure(command.action, "期望文本过长")
        }
        if (expectedResourceId != null &&
            expectedResourceId.length > DeviceLimits.MAX_EXPECTED_FIELD_LENGTH
        ) {
            return failure(command.action, "期望资源 ID 过长")
        }
        val expectedBounds = command.expectedBounds?.let { bounds ->
            if (bounds.left < 0 || bounds.top < 0 ||
                bounds.right <= bounds.left || bounds.bottom <= bounds.top
            ) {
                return failure(command.action, "期望区域不合法")
            }
            Bounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
        }
        return device.tap(
            nodeId = nodeId,
            x = null,
            y = null,
            expectedText = expectedText,
            expectedResourceId = expectedResourceId,
            expectedBounds = expectedBounds,
        ).toMessage(command.action)
    }

    private suspend fun setText(device: DeviceGateway, command: ClientMessage.Device): ServerMessage {
        val nodeId = command.nodeId?.trim().orEmpty()
        if (nodeId.length > DeviceLimits.MAX_NODE_ID_LENGTH ||
            !DeviceLimits.NODE_ID_PATTERN.matches(nodeId)) {
            return failure(command.action, "节点 ID 格式不正确")
        }
        val text = command.text.orEmpty()
        if (text.length > DeviceLimits.MAX_SET_TEXT_LENGTH) {
            return failure(command.action, "文本不能超过 ${DeviceLimits.MAX_SET_TEXT_LENGTH} 个字符")
        }
        val expectedText = normalizeExpected(command.expectedText)
        val expectedResourceId = normalizeExpected(command.expectedResourceId)
        val expectedBounds = command.expectedBounds?.let { bounds ->
            if (bounds.left < 0 || bounds.top < 0 ||
                bounds.right <= bounds.left || bounds.bottom <= bounds.top
            ) {
                return failure(command.action, "期望区域不合法")
            }
            Bounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
        }
        return device.setText(
            nodeId = nodeId,
            text = text,
            submit = command.submit,
            expectedText = expectedText,
            expectedResourceId = expectedResourceId,
            expectedBounds = expectedBounds,
        ).toMessage(command.action)
    }

    private suspend fun tapCoordinate(
        device: DeviceGateway,
        command: ClientMessage.Device,
    ): ServerMessage {
        val x = command.x ?: return failure(command.action, "需要节点 ID 或坐标")
        val y = command.y ?: return failure(command.action, "需要节点 ID 或坐标")
        if (x < 0 || y < 0 ||
            x > DeviceLimits.MAX_SCREEN_COORDINATE || y > DeviceLimits.MAX_SCREEN_COORDINATE
        ) {
            return failure(command.action, "坐标超出屏幕范围")
        }
        val screen = runCatching { device.status().screenSize }.getOrNull()
        if (screen != null && (x >= screen.width || y >= screen.height)) {
            return failure(command.action, "坐标超出屏幕范围")
        }
        return device.tap(
            nodeId = null,
            x = x,
            y = y,
            expectedText = null,
            expectedResourceId = null,
            expectedBounds = null,
        ).toMessage(command.action)
    }

    private fun normalizeExpected(value: String?): String? =
        value?.trim()?.takeIf { it.isNotEmpty() }

    private suspend fun pressKey(device: DeviceGateway, command: ClientMessage.Device): ServerMessage {
        val key = command.key?.trim()?.uppercase()?.let { name ->
            Key.entries.firstOrNull { it.name == name }
        }
        if (key == null) {
            return failure(command.action, "不支持的按键：${command.key.orEmpty()}")
        }
        val count = command.count ?: 1
        if (count !in 1..DeviceLimits.MAX_KEY_COUNT) {
            return failure(
                command.action,
                "按键次数必须在 1..${DeviceLimits.MAX_KEY_COUNT} 之间",
            )
        }
        return device.pressKey(key, count).toMessage(command.action)
    }

    private suspend fun swipe(device: DeviceGateway, command: ClientMessage.Device): ServerMessage {
        val direction = command.direction?.trim()?.uppercase()?.let { name ->
            SwipeDirection.entries.firstOrNull { it.name == name }
        }
        if (direction == null) {
            return failure(command.action, "不支持的滑动方向：${command.direction.orEmpty()}")
        }
        val durationMs = command.durationMs ?: return failure(command.action, "缺少滑动时长")
        if (durationMs !in DeviceLimits.MIN_SWIPE_DURATION_MS..DeviceLimits.MAX_SWIPE_DURATION_MS) {
            return failure(
                command.action,
                "滑动时长必须在 ${DeviceLimits.MIN_SWIPE_DURATION_MS}.." +
                    "${DeviceLimits.MAX_SWIPE_DURATION_MS} 毫秒之间",
            )
        }
        return device.swipe(direction, durationMs).toMessage(command.action)
    }

    private suspend fun screenshot(
        device: DeviceGateway,
        command: ClientMessage.Device,
    ): ServerMessage {
        val reason = command.reason?.trim().orEmpty()
        if (reason.length > DeviceLimits.MAX_REASON_LENGTH) {
            return failure(command.action, "原因不能超过 ${DeviceLimits.MAX_REASON_LENGTH} 个字符")
        }
        val screenshot = device.screenshot(reason)
        val bytes = screenshot.bytes
        if (screenshot.error != null) {
            return ServerMessage.Screenshot(
                ScreenshotDto(isBlack = screenshot.isBlack, reason = reason, error = screenshot.error),
            )
        }
        if (bytes == null) {
            return ServerMessage.Screenshot(
                ScreenshotDto(isBlack = screenshot.isBlack, reason = reason, error = "没有获取到截图"),
            )
        }
        if (bytes.size > DeviceLimits.MAX_SCREENSHOT_BYTES) {
            return ServerMessage.Screenshot(
                ScreenshotDto(isBlack = screenshot.isBlack, reason = reason, error = "截图过大"),
            )
        }
        return ServerMessage.Screenshot(
            ScreenshotDto(
                dataBase64 = Base64.getEncoder().encodeToString(bytes),
                isBlack = screenshot.isBlack,
                reason = reason,
            ),
        )
    }

    private suspend fun mediaState(device: DeviceGateway): ServerMessage =
        ServerMessage.MediaState(device.mediaState().toDto())

    private suspend fun dumpUi(
        device: DeviceGateway,
        command: ClientMessage.Device,
    ): ServerMessage {
        val reason = command.reason?.trim().orEmpty()
        if (reason.length > DeviceLimits.MAX_REASON_LENGTH) {
            return failure(command.action, "原因不能超过 ${DeviceLimits.MAX_REASON_LENGTH} 个字符")
        }
        val observation = device.dumpUi(reason.ifEmpty { null })
        if (observation.error == null) {
            lastObservation = observation
        }
        return ServerMessage.Observation(observation.toDto())
    }

    private fun com.ohmytv.core.device.ActionResult.toMessage(action: String): ServerMessage =
        ServerMessage.ActionResult(
            action = action,
            success = success,
            error = error ?: reason,
        )

    private fun failure(action: String, message: String): ServerMessage =
        ServerMessage.ActionResult(action = action, success = false, error = message)
}

private fun unavailableStatus(
    targetPackageName: String,
    message: String,
): DeviceStatusDto = DeviceStatusDto(
    channel = "none",
    available = false,
    capabilities = DeviceCapabilitiesDto(),
    message = message,
    targetPackageName = targetPackageName,
)

internal fun DeviceStatus.toDto(targetPackageName: String? = null): DeviceStatusDto = DeviceStatusDto(
    channel = channel.name.lowercase(),
    available = available,
    capabilities = capabilities.toDto(),
    message = message,
    activationHint = activationHint,
    targetPackageName = targetPackageName,
    shizukuState = shizukuState?.name?.lowercase(),
    screenWidth = screenSize?.width,
    screenHeight = screenSize?.height,
)

private fun DeviceCapabilities.toDto(): DeviceCapabilitiesDto = DeviceCapabilitiesDto(
    observe = observe,
    tap = tap,
    setText = setText,
    pressKey = pressKey,
    launchApp = launchApp,
    screenshot = screenshot,
    mediaState = mediaState,
    dumpUi = dumpUi,
    swipe = swipe,
)

internal fun MediaState.toDto(): MediaStateDto = MediaStateDto(
    playbackState = playbackState.name.lowercase(),
    positionMs = positionMs,
    durationMs = durationMs,
    volume = volume,
)

/** 把树形观测扁平化为网页可直接渲染的列表。 */
internal fun Observation.toDto(): ObservationDto = ObservationDto(
    packageName = packageName,
    nodes = flattenNodes(nodes),
    timestampMs = timestampMs,
    truncated = truncated,
    error = error,
)

private fun flattenNodes(nodes: List<UiNode>): List<UiNodeDto> {
    val result = mutableListOf<UiNodeDto>()
    nodes.forEach { appendNode(it, target = result) }
    return result
}

private fun appendNode(node: UiNode, target: MutableList<UiNodeDto>) {
    target += UiNodeDto(
        nodeId = node.nodeId,
        // 真实网关返回的是扁平节点列表，层级由 nodeId 的下标路径表达。
        depth = node.nodeId.count { it == '.' },
        text = SensitiveTextRedactor.redactNodeText(node.text, node.resourceId),
        contentDescription = SensitiveTextRedactor.redact(node.contentDescription),
        resourceId = node.resourceId,
        className = node.className,
        bounds = BoundsDto(
            left = node.bounds.left,
            top = node.bounds.top,
            right = node.bounds.right,
            bottom = node.bounds.bottom,
        ),
        clickable = node.clickable,
        focused = node.focused,
    )
    node.children.forEach { appendNode(it, target) }
}
