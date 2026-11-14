package com.ohmytv.core.asr

/**
 * ASR 录音时长与音频字节上限的单一来源。
 *
 * 交互状态机、服务端音频分片上限与手机 App 录音裁剪共用这里，
 * 避免同一组数值在多处各写一份后逐渐漂移。
 */
object AsrLimits {
    /** 短于此时长的录音视为误触，不进入识别。 */
    const val MIN_RECORDING_MILLIS: Long = 300L

    /** 录音时长上限，达到后自动结束。 */
    const val MAX_RECORDING_MILLIS: Long = 30_000L

    /** PCM 16kHz 16bit 单声道在录音上限时长对应的字节数。 */
    const val MAX_AUDIO_BYTES: Int = 960_000
}
