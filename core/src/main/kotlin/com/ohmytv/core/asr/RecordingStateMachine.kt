package com.ohmytv.core.asr

/** 录音交互阶段；语义见工单 09。 */
enum class RecordingPhase {
    IDLE,
    RECORDING,
    RECOGNIZING,
    SUCCESS,
    FAILED,
    TOO_SHORT,
}

/** 录音交互状态；只携带阶段与累计时长，保持纯数据便于测试。 */
data class RecordingState(
    val phase: RecordingPhase = RecordingPhase.IDLE,
    val durationMs: Long = 0L,
)

/**
 * 录音交互状态机。
 *
 * 纯函数实现：每个方法接收当前状态并返回新状态，不持有可变状态，
 * 便于在 core 中用 JVM 单测覆盖全部流转。手机 App 只负责按真实事件调用。
 */
class RecordingStateMachine {

    /** 非录音 / 识别状态时进入录音并重置时长；录音中或识别中重复触发无效。 */
    fun start(state: RecordingState): RecordingState {
        if (state.phase == RecordingPhase.RECORDING || state.phase == RecordingPhase.RECOGNIZING) {
            return state
        }
        return RecordingState(phase = RecordingPhase.RECORDING, durationMs = 0L)
    }

    /** 录音结束时按时长分流：不足下限进入 tooShort，否则进入识别中。 */
    fun stop(state: RecordingState): RecordingState {
        if (state.phase != RecordingPhase.RECORDING) {
            return state
        }
        val phase = if (state.durationMs < MIN_DURATION_MILLIS) {
            RecordingPhase.TOO_SHORT
        } else {
            RecordingPhase.RECOGNIZING
        }
        return state.copy(phase = phase)
    }

    /** 推进录音时长；达到上限自动结束并进入识别。非录音状态不改变状态。 */
    fun tick(state: RecordingState, deltaMs: Long): RecordingState {
        if (state.phase != RecordingPhase.RECORDING) {
            return state
        }
        val durationMs = state.durationMs + deltaMs
        if (durationMs >= MAX_DURATION_MILLIS) {
            return stop(state.copy(durationMs = durationMs))
        }
        return state.copy(durationMs = durationMs)
    }

    /** 识别完成回调；仅在识别中生效，成功进入 success，失败进入 failed。 */
    fun recognizeDone(state: RecordingState, ok: Boolean): RecordingState {
        if (state.phase != RecordingPhase.RECOGNIZING) {
            return state
        }
        val phase = if (ok) RecordingPhase.SUCCESS else RecordingPhase.FAILED
        return state.copy(phase = phase)
    }

    companion object {
        /** 短于此时长的录音视为误触，不进入识别。 */
        const val MIN_DURATION_MILLIS: Long = 300L

        /** 录音时长上限，达到后自动结束。 */
        const val MAX_DURATION_MILLIS: Long = 30_000L
    }
}
