package com.ohmytv.core.device

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MediaSessionDumpParserTest {

    @Test
    fun `按目标包名选择会话并解析播放位置与时长`() {
        val dump = """
            MediaSessionRecord{aaa com.example.one/OneService}
                state=PlaybackState {state=2, position=1000, speed=1.0}
            MediaSessionRecord{bbb com.huawei.himovceie/PlayService}
                state=PlaybackState {state=3, position=12345, speed=1.0}
                metadata: DURATION=7200000
        """.trimIndent()

        val media = MediaSessionDumpParser.parse(dump, "com.huawei.himovceie")

        assertEquals(PlaybackState.PLAYING, media.playbackState)
        assertEquals(12_345L, media.positionMs)
        assertEquals(7_200_000L, media.durationMs)
    }

    @Test
    fun `没有目标包名时使用第一个非空闲会话`() {
        val dump = """
            MediaSessionRecord{aaa com.example.one/OneService}
                state=PlaybackState {state=2, position=1000, speed=1.0}
        """.trimIndent()

        assertEquals(PlaybackState.PAUSED, MediaSessionDumpParser.parse(dump).playbackState)
    }

    @Test
    fun `播放状态数值映射到统一枚举`() {
        assertEquals(PlaybackState.IDLE, parseState(0))
        assertEquals(PlaybackState.IDLE, parseState(1))
        assertEquals(PlaybackState.PAUSED, parseState(2))
        assertEquals(PlaybackState.PLAYING, parseState(3))
        assertEquals(PlaybackState.PLAYING, parseState(4))
        assertEquals(PlaybackState.PLAYING, parseState(5))
        assertEquals(PlaybackState.BUFFERING, parseState(6))
        assertEquals(PlaybackState.UNKNOWN, parseState(7))
    }

    @Test
    fun `未知位置被归一化为空`() {
        val dump = """
            MediaSessionRecord{aaa com.example.one/OneService}
                state=PlaybackState {state=3, position=-1, speed=1.0}
        """.trimIndent()

        assertNull(MediaSessionDumpParser.parse(dump).positionMs)
    }

    @Test
    fun `没有会话时返回未知而不是空闲`() {
        assertEquals(PlaybackState.UNKNOWN, MediaSessionDumpParser.parse("no sessions").playbackState)
        assertEquals(PlaybackState.UNKNOWN, MediaSessionDumpParser.parse("").playbackState)
    }

    @Test
    fun `目标包名不存在时返回未知`() {
        val dump = """
            MediaSessionRecord{bbb com.example.two/TwoService}
                state=PlaybackState {state=3, position=100, speed=1.0}
        """.trimIndent()

        assertEquals(PlaybackState.UNKNOWN, MediaSessionDumpParser.parse(dump, "com.missing.app").playbackState)
    }

    @Test
    fun `会话缺少播放状态时返回未知`() {
        val dump = """
            MediaSessionRecord{aaa com.example.one/OneService}
                metadata: DURATION=7200000
        """.trimIndent()

        assertEquals(PlaybackState.UNKNOWN, MediaSessionDumpParser.parse(dump).playbackState)
    }

    private fun parseState(state: Int): PlaybackState {
        val dump = """
            MediaSessionRecord{aaa com.example.one/OneService}
                state=PlaybackState {state=$state, position=0, speed=1.0}
        """.trimIndent()
        return MediaSessionDumpParser.parse(dump).playbackState
    }
}
