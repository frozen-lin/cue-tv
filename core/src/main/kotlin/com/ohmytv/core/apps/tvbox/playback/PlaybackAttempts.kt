package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.playback.PlaybackErrorCode
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.core.playback.PlaybackStep
import com.ohmytv.core.playback.SourceSkipReason

/** 搜索结果解析结果：可直接使用，或带结构化错误。 */
internal sealed interface CardResolution {
    data class Ready(val keyword: String?, val searchPerformed: Boolean) : CardResolution

    data class Failed(
        val errorCode: PlaybackErrorCode,
        val message: String,
        val suggestion: String?,
    ) : CardResolution
}

/** 详情页起播尝试结果；可重试失败会进入换源流程。 */
internal sealed interface DetailAttempt {
    data class Success(val result: PlaybackResult) : DetailAttempt

    data class Failure(
        val step: PlaybackStep,
        val errorCode: PlaybackErrorCode,
        val message: String,
        val suggestion: String?,
        val mediaState: MediaState = MediaState(),
        val retryable: Boolean = false,
        val skipReason: SourceSkipReason? = null,
        val playerVisible: Boolean = false,
    ) : DetailAttempt {
        fun toOutcome(): SourcePlaybackOutcome.Failure = SourcePlaybackOutcome.Failure(
            reason = skipReason,
            message = message,
            suggestion = suggestion,
            mediaState = mediaState,
            playerVisible = playerVisible,
            step = step,
        )

        fun toResult(): PlaybackResult = PlaybackResult(
            success = false,
            step = step,
            mediaState = mediaState,
            errorCode = errorCode,
            error = SensitiveTextRedactor.redact(message),
            suggestion = SensitiveTextRedactor.redact(suggestion),
        )
    }
}
