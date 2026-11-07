package com.ohmytv.core.agent

import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.device.SwipeDirection
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes
import com.ohmytv.core.playback.PlaybackRequest
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.core.playback.PlaybackRunner
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.vision.VisionClient
import com.ohmytv.protocol.DeviceLimits
import com.ohmytv.protocol.PlaybackActionNames
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.UUID

private val CONTROL_CHARACTER_PATTERN = Regex("[\\u0000-\\u001F\\u007F]")
private const val MAX_WAIT_MS: Long = 10_000L
private const val MIN_TEXT_NODES_FOR_VISION: Int = 3
private const val MAX_ARGUMENTS_SUMMARY_LENGTH: Int = 200
private const val DEFAULT_SWIPE_DURATION_MS: Long = 300L

/**
 * 固定工具执行器。所有参数在调用设备前校验，失败返回结构化结果而不是抛出。
 *
 * 高层工具复用 06/07 的搜索结果和确定性起播编排；不暴露通用 shell。
 */
class AgentTools(
    private val device: DeviceGateway,
    private val search: SearchGateway? = null,
    private val playback: PlaybackRunner? = null,
    private val config: AgentConfig = AgentConfig(),
    private val targetPackageName: String? = null,
    private val allowedLaunchPackages: Set<String> = emptySet(),
    private val isActive: () -> Boolean = { true },
    /** 可选视觉模型；未配置时截图和观测仍返回结构化说明。 */
    private val vision: VisionClient? = null,
    /** 可选提问门；未配置时 ask_user 返回结构化错误。 */
    private val questionGate: AgentQuestionGate = UnavailableQuestionGate,
) {

    /** 最近一次起播结果，用于 finish 未提供片名/剧集时补全摘要。 */
    private var lastPlayback: PlaybackResult? = null

    suspend fun execute(call: AgentToolCall, observation: com.ohmytv.core.device.Observation): AgentToolResult {
        return try {
            when (call.name) {
                "observe" -> observe()
                "tap" -> tap(call.arguments, observation)
                "set_text" -> setText(call.arguments, observation)
                "press_key" -> pressKey(call.arguments)
                "swipe" -> swipe(call.arguments)
                "launch_app" -> launchApp(call.arguments)
                "wait" -> wait(call.arguments)
                "screenshot" -> screenshot(call.arguments)
                "media_state" -> mediaState()
                "ask_user" -> askUser(call.arguments)
                "finish" -> finish(call.arguments)
                "fail" -> fail(call.arguments)
                "search" -> search(call.arguments)
                "play" -> play(call.arguments, switchSource = false)
                "switch_source" -> play(call.arguments, switchSource = true)
                "playback_action" -> playbackAction(call.arguments)
                else -> failure(call.name, "不支持的工具：${call.name}")
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failure(call.name, "工具执行失败")
        }
    }

    /** 生成可写入提示词和审计日志的参数摘要；已脱敏。 */
    fun argumentsSummary(call: AgentToolCall): String {
        val raw = call.arguments.toString()
        val redacted = SensitiveTextRedactor.redact(raw) ?: ""
        return if (redacted.length <= MAX_ARGUMENTS_SUMMARY_LENGTH) {
            redacted
        } else {
            redacted.take(MAX_ARGUMENTS_SUMMARY_LENGTH) + "…"
        }
    }

    private suspend fun observe(): AgentToolResult {
        val observation = device.observe()
        val baseSummary = if (observation.error != null) {
            "读取界面失败：${observation.error}"
        } else {
            "已读取界面，包名=${observation.packageName ?: "未知"}，节点数=${observation.flattenNodes().size}"
        }
        val visionSummary = if (observation.error == null &&
            effectiveTextNodeCount(observation) < MIN_TEXT_NODES_FOR_VISION
        ) {
            describeWithVision("UI 树有效文本节点不足")
        } else {
            null
        }
        val summary = listOfNotNull(baseSummary, visionSummary).joinToString("；")
        return AgentToolResult(
            toolName = "observe",
            success = observation.error == null,
            summary = redact(summary),
            observation = observation,
        )
    }

    /** 有效文本节点少于 3 个时才调用视觉模型；失败不影响观测结果。 */
    private suspend fun describeWithVision(reason: String): String {
        val client = vision ?: return "视觉模型未配置"
        val shot = device.screenshot(reason)
        if (shot.error != null) {
            return "视觉回退失败：${shot.error}"
        }
        val description = runCatching { client.describe(shot, reason) }.getOrNull()
            ?: return "视觉回退失败"
        if (!description.available) {
            return description.error ?: "视觉模型未配置"
        }
        return buildString {
            append("视觉描述：")
            append(description.description ?: "无")
            if (description.suggestions.isNotEmpty()) {
                append("；建议：")
                append(description.suggestions.joinToString("、"))
            }
        }
    }

    private fun effectiveTextNodeCount(observation: com.ohmytv.core.device.Observation): Int =
        observation.flattenNodes().count { node ->
            !node.displayText().isNullOrBlank() || !node.contentDescription.isNullOrBlank()
        }

    private suspend fun tap(
        arguments: JsonObject,
        observation: com.ohmytv.core.device.Observation,
    ): AgentToolResult {
        val nodeId = arguments.stringOrNull("nodeId")
        if (nodeId != null) {
            val validation = validateNodeId(nodeId)
            if (validation != null) {
                return failure("tap", validation)
            }
            val node = observation.flattenNodes().firstOrNull { it.nodeId == nodeId }
                ?: return failure("tap", "节点已过期，请重新观察界面")
            val result = device.tap(
                nodeId = node.nodeId,
                expectedText = node.displayText(),
                expectedResourceId = node.resourceId,
                expectedBounds = node.bounds,
            )
            return actionResult("tap", result.success, result.error ?: "已点击节点 ${node.nodeId}")
        }

        val x = arguments.intOrNull("x")
        val y = arguments.intOrNull("y")
        if (x == null || y == null) {
            return failure("tap", "需要提供 nodeId 或 x、y 坐标")
        }
        val screen = device.status().screenSize
            ?: return failure("tap", "无法确认屏幕尺寸，请改用 nodeId 点击")
        if (x !in 0..screen.width || y !in 0..screen.height) {
            return failure("tap", "坐标超出屏幕范围")
        }
        // 坐标必须命中当前观测中的节点，否则无法做危险操作分类，直接拒绝。
        observation.flattenNodes().firstOrNull { it.bounds.contains(x, y) }
            ?: return failure("tap", "无法定位坐标对应节点，请使用 nodeId")
        val result = device.tap(x = x, y = y)
        return actionResult("tap", result.success, result.error ?: "已点击坐标 ($x, $y)")
    }

    private suspend fun setText(
        arguments: JsonObject,
        observation: com.ohmytv.core.device.Observation,
    ): AgentToolResult {
        val nodeId = arguments.stringOrNull("nodeId")
            ?: return failure("set_text", "缺少 nodeId")
        validateNodeId(nodeId)?.let { return failure("set_text", it) }
        val text = arguments.stringOrNull("text")
            ?: return failure("set_text", "缺少文本")
        if (text.length > DeviceLimits.MAX_SET_TEXT_LENGTH) {
            return failure("set_text", "文本不能超过 ${DeviceLimits.MAX_SET_TEXT_LENGTH} 个字符")
        }
        // 用当前观测校验节点，跨通道写入前拒绝已变化的节点。
        val node = observation.flattenNodes().firstOrNull { it.nodeId == nodeId }
            ?: return failure("set_text", "节点已过期，请重新观察界面")
        val submit = arguments.booleanOrDefault("submit", false)
        val result = device.setText(
            nodeId = nodeId,
            text = text,
            submit = submit,
            expectedText = node.displayText(),
            expectedResourceId = node.resourceId,
            expectedBounds = node.bounds,
        )
        return actionResult("set_text", result.success, result.error ?: "已输入文本")
    }

    private suspend fun pressKey(arguments: JsonObject): AgentToolResult {
        val rawKey = arguments.stringOrNull("key")
            ?: return failure("press_key", "缺少按键")
        val key = Key.values().firstOrNull { it.name.equals(rawKey, ignoreCase = true) }
            ?: return failure("press_key", "不支持的按键：$rawKey")
        val count = arguments.intOrNull("count") ?: 1
        if (count !in 1..DeviceLimits.MAX_KEY_COUNT) {
            return failure("press_key", "按键次数必须在 1..${DeviceLimits.MAX_KEY_COUNT} 之间")
        }
        val result = device.pressKey(key, count)
        return actionResult("press_key", result.success, result.error ?: "已发送按键 $key")
    }

    private suspend fun swipe(arguments: JsonObject): AgentToolResult {
        val rawDirection = arguments.stringOrNull("direction")
            ?: return failure("swipe", "缺少滑动方向")
        val direction = SwipeDirection.values()
            .firstOrNull { it.name.equals(rawDirection, ignoreCase = true) }
            ?: return failure("swipe", "不支持的滑动方向：$rawDirection")
        val duration = arguments.longOrNull("durationMs") ?: DEFAULT_SWIPE_DURATION_MS
        if (duration !in DeviceLimits.MIN_SWIPE_DURATION_MS..DeviceLimits.MAX_SWIPE_DURATION_MS) {
            return failure(
                "swipe",
                "滑动时长必须在 ${DeviceLimits.MIN_SWIPE_DURATION_MS}.." +
                    "${DeviceLimits.MAX_SWIPE_DURATION_MS} 毫秒之间",
            )
        }
        val result = device.swipe(direction, duration)
        return actionResult("swipe", result.success, result.error ?: "已向 $direction 滑动")
    }

    private suspend fun launchApp(arguments: JsonObject): AgentToolResult {
        val packageName = arguments.stringOrNull("packageName")
            ?: return failure("launch_app", "缺少包名")
        val allowed = buildSet {
            targetPackageName?.let { add(it) }
            addAll(allowedLaunchPackages)
        }
        if (packageName !in allowed) {
            return failure("launch_app", "包名不在白名单内：$packageName")
        }
        val result = device.launchApp(packageName)
        return actionResult("launch_app", result.success, result.error ?: "已启动 $packageName")
    }

    private suspend fun wait(arguments: JsonObject): AgentToolResult {
        val ms = arguments.longOrNull("ms")
            ?: return failure("wait", "缺少等待时间")
        if (ms !in 1..MAX_WAIT_MS) {
            return failure("wait", "等待时间必须在 1..$MAX_WAIT_MS 毫秒之间")
        }
        device.waitFor(ms)
        return AgentToolResult("wait", success = true, summary = "已等待 ${ms}ms")
    }

    private suspend fun screenshot(arguments: JsonObject): AgentToolResult {
        val reason = arguments.stringOrNull("reason")?.take(DeviceLimits.MAX_REASON_LENGTH)
            ?: "Agent 截图"
        val shot = device.screenshot(reason)
        if (shot.error != null) {
            return AgentToolResult(
                toolName = "screenshot",
                success = false,
                summary = redact("截图失败：${shot.error}"),
            )
        }
        val client = vision
        if (client == null) {
            val summary = if (shot.isBlack) {
                "截图完成，画面可能黑屏；视觉模型未配置"
            } else {
                "截图完成；视觉模型未配置"
            }
            return AgentToolResult("screenshot", success = true, summary = redact(summary))
        }
        val description = runCatching { client.describe(shot, reason) }.getOrNull()
        val summary = when {
            description == null -> "截图完成，但视觉描述失败"
            !description.available -> description.error ?: "视觉模型未配置"
            else -> buildString {
                append("截图完成")
                if (shot.isBlack) append("，画面可能黑屏")
                append("；视觉描述：")
                append(description.description ?: "无")
                if (description.suggestions.isNotEmpty()) {
                    append("；建议：")
                    append(description.suggestions.joinToString("、"))
                }
            }
        }
        return AgentToolResult("screenshot", success = true, summary = redact(summary))
    }

    private suspend fun mediaState(): AgentToolResult {
        val media = device.mediaState()
        return AgentToolResult(
            toolName = "media_state",
            success = true,
            summary = "播放状态：${media.playbackState.name.lowercase()}",
            mediaState = media,
        )
    }

    private suspend fun askUser(arguments: JsonObject): AgentToolResult {
        val question = arguments.stringOrNull("question")
            ?: return failure("ask_user", "缺少问题")
        val answer = questionGate.ask(
            AgentQuestionRequest(
                id = UUID.randomUUID().toString(),
                question = question,
                defaultValue = arguments.stringOrNull("defaultValue"),
            ),
        )
        return when (answer) {
            is AgentAnswer.Answered -> AgentToolResult(
                toolName = "ask_user",
                success = true,
                summary = redact("用户回答：${answer.answer}"),
            )

            AgentAnswer.Timeout -> AgentToolResult(
                toolName = "ask_user",
                success = false,
                summary = "等待用户回答超时",
                terminal = AgentTerminal.Fail(
                    reason = "等待用户回答超时",
                    errorCode = AgentErrorCode.USER_INPUT_TIMEOUT,
                ),
            )

            AgentAnswer.Unavailable -> AgentToolResult(
                toolName = "ask_user",
                success = false,
                summary = "无法向用户提问",
                terminal = AgentTerminal.Fail(
                    reason = "无法向用户提问，请确认手机连接正常",
                    errorCode = AgentErrorCode.INVALID_REQUEST,
                ),
            )
        }
    }

    private fun finish(arguments: JsonObject): AgentToolResult {
        val success = arguments.booleanOrDefault("success", true)
        val playback = lastPlayback
        val title = arguments.stringOrNull("title") ?: playback?.title
        val source = arguments.stringOrNull("source") ?: playback?.source
        val episode = arguments.intOrNull("episode") ?: playback?.episode
        val summary = arguments.stringOrNull("summary")
            ?: if (playback?.success == true) {
                playbackSummary(playback, title, episode)
            } else if (success) {
                "任务完成"
            } else {
                "任务未完成"
            }
        return AgentToolResult(
            toolName = "finish",
            success = success,
            summary = redact(summary),
            mediaState = playback?.mediaState,
            terminal = AgentTerminal.Finish(
                success = success,
                summary = redact(summary) ?: "任务完成",
                title = redactNullable(title),
                source = redactNullable(source),
                episode = episode,
                mediaState = playback?.mediaState,
            ),
        )
    }

    private fun fail(arguments: JsonObject): AgentToolResult {
        val reason = arguments.stringOrNull("reason") ?: "任务无法继续"
        return AgentToolResult(
            toolName = "fail",
            success = false,
            summary = redact(reason),
            terminal = AgentTerminal.Fail(reason = redact(reason)),
        )
    }

    private suspend fun search(arguments: JsonObject): AgentToolResult {
        val keyword = arguments.stringOrNull("keyword")
            ?: return failure("search", "缺少关键词")
        validateKeyword(keyword)?.let { return failure("search", it) }
        val gateway = search ?: return failure("search", "搜索服务未初始化")
        val outcome = gateway.search(keyword)
        if (!outcome.success) {
            return AgentToolResult(
                toolName = "search",
                success = false,
                summary = redact(outcome.message ?: "搜索失败"),
            )
        }
        val titles = outcome.cards.take(3).mapNotNull {
            SensitiveTextRedactor.redact(it.title)
        }
        val summary = buildString {
            append("搜索到 ${outcome.resultCount ?: outcome.cards.size}")
            append("/${outcome.totalSources ?: outcome.cards.size} 个结果")
            if (titles.isNotEmpty()) {
                append("：")
                append(titles.joinToString("、"))
            }
        }
        return AgentToolResult("search", success = true, summary = redact(summary))
    }

    private suspend fun play(arguments: JsonObject, switchSource: Boolean): AgentToolResult {
        val toolName = if (switchSource) "switch_source" else "play"
        val keyword = arguments.stringOrNull("keyword")
        val cardNodeId = arguments.stringOrNull("cardNodeId")
        if (keyword == null && cardNodeId == null) {
            return failure(toolName, "需要提供关键词或已选结果")
        }
        keyword?.let { validateKeyword(it) }?.let { return failure(toolName, it) }
        cardNodeId?.let { validateNodeId(it) }?.let { return failure(toolName, it) }
        val episode = arguments.intOrNull("episode") ?: 1
        if (episode !in 1..DeviceLimits.MAX_EPISODE_INDEX) {
            return failure(toolName, "剧集序号必须在 1..${DeviceLimits.MAX_EPISODE_INDEX} 之间")
        }
        val runner = playback ?: return failure(toolName, "播放服务未初始化")
        val request = PlaybackRequest(
            keyword = keyword,
            cardNodeId = cardNodeId,
            episode = episode,
            fullscreen = arguments.booleanOrDefault("fullscreen", true),
        )
        // 07 未暴露“排除来源”接口；这里重新调用起播编排，触发其黑屏/VIP 换源逻辑。
        // 若当前来源仍可用，不保证切换到不同来源。
        val result = runner.play(request, isActive)
        lastPlayback = result
        if (!result.success) {
            return AgentToolResult(
                toolName = toolName,
                success = false,
                summary = redact(result.error ?: "播放失败"),
                mediaState = result.mediaState,
            )
        }
        val summary = if (switchSource) {
            "已重新起播并尝试换源：" + playbackSummary(result, result.title, result.episode)
        } else {
            playbackSummary(result, result.title, result.episode)
        }
        return AgentToolResult(
            toolName = toolName,
            success = true,
            summary = redact(summary),
            mediaState = result.mediaState,
        )
    }

    private suspend fun playbackAction(arguments: JsonObject): AgentToolResult {
        val action = arguments.stringOrNull("action")
            ?: return failure("playback_action", "缺少播放控制动作")
        if (action !in PlaybackActionNames.ALL) {
            return failure("playback_action", "不支持的播放控制动作：$action")
        }
        val key = when (action) {
            PlaybackActionNames.PLAY_PAUSE -> Key.MEDIA_PLAY_PAUSE
            PlaybackActionNames.VOLUME_UP -> Key.VOLUME_UP
            PlaybackActionNames.VOLUME_DOWN -> Key.VOLUME_DOWN
            PlaybackActionNames.FAST_FORWARD -> Key.MEDIA_FAST_FORWARD
            PlaybackActionNames.BACK -> Key.BACK
            else -> return failure("playback_action", "不支持的播放控制动作：$action")
        }
        val result = device.pressKey(key)
        if (!result.success) {
            return actionResult("playback_action", false, result.error ?: "播放控制失败")
        }
        val media = runCatching { device.mediaState() }.getOrNull()
        return AgentToolResult(
            toolName = "playback_action",
            success = true,
            summary = redact("已执行播放控制：$action"),
            mediaState = media,
        )
    }

    private fun validateKeyword(keyword: String): String? {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) {
            return "关键词不能为空"
        }
        if (trimmed.length > DeviceLimits.MAX_SEARCH_KEYWORD_LENGTH) {
            return "关键词不能超过 ${DeviceLimits.MAX_SEARCH_KEYWORD_LENGTH} 个字符"
        }
        if (CONTROL_CHARACTER_PATTERN.containsMatchIn(trimmed)) {
            return "关键词包含非法字符"
        }
        return null
    }

    private fun validateNodeId(nodeId: String): String? {
        if (nodeId.length > DeviceLimits.MAX_NODE_ID_LENGTH ||
            !DeviceLimits.NODE_ID_PATTERN.matches(nodeId)
        ) {
            return "节点 ID 格式不正确"
        }
        return null
    }

    private fun playbackSummary(result: PlaybackResult, title: String?, episode: Int?): String {
        val safeTitle = SensitiveTextRedactor.redact(title) ?: "节目"
        val episodeText = episode?.let { " 第 $it 集" } ?: ""
        val source = SensitiveTextRedactor.redact(result.source)
        return buildString {
            append("已开始播放《$safeTitle》$episodeText")
            if (!source.isNullOrBlank()) {
                append("，来源：$source")
            }
        }
    }

    private fun actionResult(toolName: String, success: Boolean, message: String?): AgentToolResult =
        AgentToolResult(
            toolName = toolName,
            success = success,
            summary = redact(message ?: if (success) "操作成功" else "操作失败") ?: "操作失败",
        )

    private fun failure(toolName: String, message: String): AgentToolResult =
        AgentToolResult(
            toolName = toolName,
            success = false,
            summary = redact(message) ?: "工具执行失败",
        )

    private fun redact(text: String?): String = SensitiveTextRedactor.redact(text).orEmpty()

    private fun redactNullable(text: String?): String? = SensitiveTextRedactor.redact(text)

    private fun JsonObject.stringOrNull(name: String): String? =
        (this[name] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.intOrNull(name: String): Int? =
        (this[name] as? JsonPrimitive)?.content?.toIntOrNull()

    private fun JsonObject.longOrNull(name: String): Long? =
        (this[name] as? JsonPrimitive)?.content?.toLongOrNull()

    private fun JsonObject.booleanOrDefault(name: String, default: Boolean): Boolean =
        (this[name] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: default

    private fun Bounds.contains(x: Int, y: Int): Boolean =
        x in left..right && y in top..bottom
}
