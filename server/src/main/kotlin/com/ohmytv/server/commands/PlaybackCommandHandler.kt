package com.ohmytv.server.commands
import com.ohmytv.server.TvAgentConfig
import com.ohmytv.server.support.ConnectionCommandLimiter

import com.ohmytv.core.apps.TargetAppResolution
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.playback.PlaybackErrorCode
import com.ohmytv.core.playback.PlaybackOrchestratorPort
import com.ohmytv.core.playback.PlaybackProgress
import com.ohmytv.core.playback.PlaybackRequest
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.core.playback.PlaybackStep
import com.ohmytv.core.playback.SourceAttempt
import com.ohmytv.core.search.SearchOutcome
import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.DeviceLimits
import com.ohmytv.protocol.PlaybackActionNames
import com.ohmytv.protocol.PlaybackStateDto
import com.ohmytv.protocol.SourceAttemptDto
import kotlinx.coroutines.CancellationException
import java.util.logging.Level
import java.util.logging.Logger

private val CONTROL_CHARACTER_PATTERN = Regex("[\\u0000-\\u001F\\u007F]")
private const val MAX_PLAYS_PER_WINDOW: Int = 1
private const val PLAY_WINDOW_MILLIS: Long = 2_000L
private const val MAX_ACTIONS_PER_SECOND: Int = 10

private val logger: Logger = Logger.getLogger(PlaybackCommandHandler::class.java.name)

/**
 * 播放命令的协议边界：校验关键词、剧集序号、卡片 nodeId 和动作枚举，
 * 再交给确定性编排器或固定按键映射执行。
 */
internal class PlaybackCommandHandler(
    private val orchestrator: PlaybackOrchestratorPort?,
    private val device: DeviceGateway?,
    private val config: TvAgentConfig,
    private val playLimiter: ConnectionCommandLimiter = ConnectionCommandLimiter(
        maxCommands = MAX_PLAYS_PER_WINDOW,
        windowMillis = PLAY_WINDOW_MILLIS,
    ),
    private val actionLimiter: ConnectionCommandLimiter = ConnectionCommandLimiter(
        maxCommands = MAX_ACTIONS_PER_SECOND,
        windowMillis = 1_000L,
    ),
    /** 按当前目标应用取编排端口；未注入时退化为装配期端口。 */
    private val orchestratorProvider: (String?) -> PlaybackOrchestratorPort? = { orchestrator },
    /** 当前默认应用的解析结果；未注入时没有插件上下文。 */
    private val defaultAppResolution: () -> TargetAppResolution = { TargetAppResolution() },
) {
    /**
     * 电视的媒体会话在暂停后会消失，`dumpsys media_session` 读不到 PAUSED。
     * 记住最近一次已知状态，让播放/暂停键的回执可以给出可读的暂停/继续状态。
     */
    @Volatile
    private var lastKnownToggleState: PlaybackState = PlaybackState.UNKNOWN
    fun playValidationError(message: ClientMessage.Play): String? {
        val keyword = message.keyword?.trim().orEmpty()
        val nodeId = message.cardNodeId?.trim().orEmpty()
        if (keyword.isEmpty() && nodeId.isEmpty()) {
            return "需要提供片名或选择一个搜索结果"
        }
        if (keyword.isNotEmpty()) {
            if (keyword.length > DeviceLimits.MAX_SEARCH_KEYWORD_LENGTH) {
                return "片名不能超过 ${DeviceLimits.MAX_SEARCH_KEYWORD_LENGTH} 个字符"
            }
            if (CONTROL_CHARACTER_PATTERN.containsMatchIn(keyword)) {
                return "片名包含非法字符"
            }
        }
        if (nodeId.isNotEmpty()) {
            if (nodeId.length > DeviceLimits.MAX_NODE_ID_LENGTH ||
                !DeviceLimits.NODE_ID_PATTERN.matches(nodeId)
            ) {
                return "搜索结果节点 ID 格式不正确"
            }
        }
        if (message.episode !in 1..DeviceLimits.MAX_EPISODE_INDEX) {
            return "剧集序号必须在 1..${DeviceLimits.MAX_EPISODE_INDEX} 之间"
        }
        if ((message.cardTitle?.length ?: 0) > DeviceLimits.MAX_CARD_FIELD_LENGTH) {
            return "结果标题过长"
        }
        if ((message.cardSource?.length ?: 0) > DeviceLimits.MAX_CARD_FIELD_LENGTH) {
            return "结果来源过长"
        }
        return null
    }

    fun allowPlay(nowMillis: Long): Boolean = playLimiter.allow(nowMillis)

    fun playRateLimited(): PlaybackStateDto = PlaybackStateDto(
        step = PlaybackStep.SEARCHING.name.lowercase(),
        success = false,
        message = "播放请求过于频繁",
        errorCode = "RATE_LIMITED",
        error = "播放请求过于频繁，请稍后再试",
        suggestion = "请等待两秒后再试。",
        fastForwardSupported = config.fastForwardSupported,
    )

    suspend fun play(
        message: ClientMessage.Play,
        cachedSearch: SearchOutcome?,
        isActive: () -> Boolean = { true },
        onProgress: suspend (PlaybackProgress) -> Unit,
    ): PlaybackResult {
        val resolution = defaultAppResolution()
        val targetPluginId = resolution.targetPlugin?.plugin?.id
        val playOrchestrator = orchestratorProvider(targetPluginId)
            ?: return PlaybackResult(
                success = false,
                step = PlaybackStep.SEARCHING,
                errorCode = PlaybackErrorCode.DEVICE_UNAVAILABLE,
                error = "${resolution.targetDisplayName ?: "当前默认应用"}没有可用的起播编排",
                suggestion = "请指定其他应用，或使用语音任务直接控制该应用。",
            )
        val request = PlaybackRequest(
            keyword = message.keyword?.trim()?.takeIf { it.isNotEmpty() },
            cardNodeId = message.cardNodeId?.trim()?.takeIf { it.isNotEmpty() },
            cardTitle = message.cardTitle,
            cardSource = message.cardSource,
            episode = message.episode,
            fullscreen = message.fullscreen,
        )
        lastKnownToggleState = PlaybackState.UNKNOWN
        return try {
            val played = playOrchestrator.play(request, cachedSearch, isActive, onProgress)
            if (played.success) {
                lastKnownToggleState = played.mediaState.playbackState
                played
            } else {
                // 默认应用起播失败时明确告诉用户还有别的应用可选，编排器不会自动换应用。
                played.copy(
                    suggestion = listOfNotNull(played.suggestion, "请指定其他应用。")
                        .distinct()
                        .joinToString(" "),
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            logger.log(Level.WARNING, "播放编排失败", error)
            PlaybackResult(
                success = false,
                step = PlaybackStep.SEARCHING,
                errorCode = PlaybackErrorCode.INTERNAL_ERROR,
                error = "播放流程执行失败",
                suggestion = "请稍后重试。",
            )
        }
    }

    fun actionValidationError(action: String): String? {
        if (action !in PlaybackActionNames.ALL) {
            return "不支持的播放控制动作：$action"
        }
        return null
    }

    fun allowAction(nowMillis: Long): Boolean = actionLimiter.allow(nowMillis)

    fun actionRateLimited(): PlaybackStateDto = PlaybackStateDto(
        step = "control",
        success = false,
        message = "操作过于频繁",
        errorCode = "RATE_LIMITED",
        error = "操作过于频繁，请稍后再试",
        fastForwardSupported = config.fastForwardSupported,
    )

    suspend fun executeAction(action: String): PlaybackStateDto {
        val gateway = device ?: return PlaybackStateDto(
            step = "control",
            success = false,
            errorCode = "UNAVAILABLE",
            error = "设备网关未初始化",
            suggestion = "请重新启动电视端应用后重试。",
            fastForwardSupported = config.fastForwardSupported,
        )
        val key = action.toKey()
            ?: return PlaybackStateDto(
                step = "control",
                success = false,
                errorCode = "UNSUPPORTED_ACTION",
                error = "不支持的播放控制动作：$action",
                fastForwardSupported = config.fastForwardSupported,
            )
        val result = try {
            gateway.pressKey(key)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            logger.log(Level.WARNING, "播放控制失败", error)
            return PlaybackStateDto(
                step = "control",
                success = false,
                errorCode = "CONTROL_FAILED",
                error = "播放控制执行失败",
                suggestion = "请检查电视端控制通道后重试。",
                fastForwardSupported = config.fastForwardSupported,
            )
        }
        if (!result.success) {
            return PlaybackStateDto(
                step = "control",
                success = false,
                errorCode = "CONTROL_FAILED",
                error = SensitiveTextRedactor.redact(result.error) ?: "播放控制执行失败",
                suggestion = "请检查电视端控制通道后重试。",
                fastForwardSupported = config.fastForwardSupported,
            )
        }
        val media = runCatching { gateway.mediaState() }.getOrNull()
        val effectiveState = resolveEffectiveState(action, media)
        val mediaDto = media
            ?.copy(playbackState = effectiveState)
            ?.toDto()
        return PlaybackStateDto(
            step = "control",
            success = true,
            message = action.toLabel(),
            mediaState = mediaDto,
            fastForwardSupported = config.fastForwardSupported,
        )
    }

    private fun resolveEffectiveState(action: String, media: MediaState?): PlaybackState {
        val raw = media?.playbackState ?: PlaybackState.UNKNOWN
        if (action != PlaybackActionNames.PLAY_PAUSE) {
            if (raw == PlaybackState.PLAYING ||
                raw == PlaybackState.BUFFERING ||
                raw == PlaybackState.PAUSED
            ) {
                lastKnownToggleState = raw
            }
            if (action == PlaybackActionNames.BACK) {
                lastKnownToggleState = PlaybackState.UNKNOWN
            }
            return raw
        }
        val effective = when {
            raw == PlaybackState.PLAYING || raw == PlaybackState.BUFFERING -> PlaybackState.PAUSED
            raw == PlaybackState.PAUSED -> PlaybackState.PLAYING
            lastKnownToggleState == PlaybackState.PLAYING ||
                lastKnownToggleState == PlaybackState.BUFFERING -> PlaybackState.PAUSED
            lastKnownToggleState == PlaybackState.PAUSED -> PlaybackState.PLAYING
            else -> raw
        }
        lastKnownToggleState = effective
        return effective
    }

    private fun String.toKey(): Key? = when (this) {
        PlaybackActionNames.PLAY_PAUSE -> Key.MEDIA_PLAY_PAUSE
        PlaybackActionNames.VOLUME_UP -> Key.VOLUME_UP
        PlaybackActionNames.VOLUME_DOWN -> Key.VOLUME_DOWN
        PlaybackActionNames.FAST_FORWARD -> Key.MEDIA_FAST_FORWARD
        PlaybackActionNames.BACK -> Key.BACK
        else -> null
    }

    private fun String.toLabel(): String = when (this) {
        PlaybackActionNames.PLAY_PAUSE -> "已发送播放/暂停"
        PlaybackActionNames.VOLUME_UP -> "音量已加"
        PlaybackActionNames.VOLUME_DOWN -> "音量已减"
        PlaybackActionNames.FAST_FORWARD -> "已发送快进"
        PlaybackActionNames.BACK -> "已发送返回"
        else -> "已执行播放控制"
    }
}

/** 播放进度映射为网页 DTO；所有文本再次脱敏。 */
internal fun PlaybackProgress.toDto(fastForwardSupported: Boolean? = null): PlaybackStateDto =
    PlaybackStateDto(
        step = step.name.lowercase(),
        success = true,
        message = SensitiveTextRedactor.redact(message),
        title = SensitiveTextRedactor.redact(title),
        source = SensitiveTextRedactor.redact(source),
        episode = episode,
        fullscreen = fullscreen,
        mediaState = mediaState?.toDto(),
        fastForwardSupported = fastForwardSupported,
        attemptedSources = attemptedSources.map { it.toDto() },
        finalSource = SensitiveTextRedactor.redact(finalSource),
    )

/** 播放结果映射为网页 DTO；只输出展示字段和结构化错误。 */
internal fun PlaybackResult.toDto(fastForwardSupported: Boolean? = null): PlaybackStateDto =
    PlaybackStateDto(
        step = step.name.lowercase(),
        success = success,
        title = SensitiveTextRedactor.redact(title),
        source = SensitiveTextRedactor.redact(source),
        episode = episode,
        fullscreen = fullscreen,
        mediaState = mediaState.toDto(),
        errorCode = errorCode?.name,
        error = SensitiveTextRedactor.redact(error),
        suggestion = SensitiveTextRedactor.redact(suggestion),
        fastForwardSupported = fastForwardSupported,
        attemptedSources = attemptedSources.map { it.toDto() },
        finalSource = SensitiveTextRedactor.redact(finalSource),
    )

/** 来源尝试记录映射为协议 DTO；来源名和说明再次脱敏。 */
internal fun SourceAttempt.toDto(): SourceAttemptDto = SourceAttemptDto(
    source = SensitiveTextRedactor.redact(source) ?: "",
    success = success,
    skipped = skipped,
    reason = reason?.name,
    message = SensitiveTextRedactor.redact(message),
)
