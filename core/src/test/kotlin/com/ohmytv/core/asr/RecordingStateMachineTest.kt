package com.ohmytv.core.asr

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 录音交互状态机测试。
 *
 * 语义来自工单 09：idle / recording / recognizing / success / failed / tooShort，
 * 最短 300 毫秒、最长 30 秒。
 */
class RecordingStateMachineTest {

    private val machine = RecordingStateMachine()

    @Test
    fun `初始状态为 idle 且时长为零`() {
        val state = RecordingState()
        assertEquals(RecordingPhase.IDLE, state.phase)
        assertEquals(0L, state.durationMs)
    }

    @Test
    fun `非录音状态开始进入 recording 并重置时长`() {
        val state = machine.start(RecordingState(phase = RecordingPhase.FAILED, durationMs = 5_000))
        assertEquals(RecordingPhase.RECORDING, state.phase)
        assertEquals(0L, state.durationMs)
    }

    @Test
    fun `录音中与识别中重复开始无效`() {
        val recording = RecordingState(phase = RecordingPhase.RECORDING, durationMs = 1_000)
        assertEquals(recording, machine.start(recording))

        val recognizing = RecordingState(phase = RecordingPhase.RECOGNIZING, durationMs = 1_000)
        assertEquals(recognizing, machine.start(recognizing))
    }

    @Test
    fun `录音时长不足 300 毫秒结束时进入 tooShort`() {
        val state = RecordingState(phase = RecordingPhase.RECORDING, durationMs = 299)
        assertEquals(RecordingPhase.TOO_SHORT, machine.stop(state).phase)
    }

    @Test
    fun `录音时长达到 300 毫秒结束时进入 recognizing`() {
        val state = RecordingState(phase = RecordingPhase.RECORDING, durationMs = 300)
        assertEquals(RecordingPhase.RECOGNIZING, machine.stop(state).phase)
    }

    @Test
    fun `非录音状态结束无效`() {
        val idle = RecordingState()
        assertEquals(idle, machine.stop(idle))
    }

    @Test
    fun `tick 仅在录音时累加时长`() {
        val recording = RecordingState(phase = RecordingPhase.RECORDING, durationMs = 100)
        val ticked = machine.tick(recording, 50)
        assertEquals(RecordingPhase.RECORDING, ticked.phase)
        assertEquals(150L, ticked.durationMs)

        val idle = RecordingState()
        assertEquals(idle, machine.tick(idle, 50))
    }

    @Test
    fun `tick 达到 30 秒上限自动进入 recognizing`() {
        val state = RecordingState(phase = RecordingPhase.RECORDING, durationMs = 29_950)
        assertEquals(RecordingPhase.RECOGNIZING, machine.tick(state, 50).phase)
    }

    @Test
    fun `识别成功从 recognizing 进入 success`() {
        val state = RecordingState(phase = RecordingPhase.RECOGNIZING)
        assertEquals(RecordingPhase.SUCCESS, machine.recognizeDone(state, ok = true).phase)
    }

    @Test
    fun `识别失败从 recognizing 进入 failed`() {
        val state = RecordingState(phase = RecordingPhase.RECOGNIZING)
        assertEquals(RecordingPhase.FAILED, machine.recognizeDone(state, ok = false).phase)
    }

    @Test
    fun `非识别状态调用 recognizeDone 无效`() {
        val idle = RecordingState()
        assertEquals(idle, machine.recognizeDone(idle, ok = true))
    }
}
