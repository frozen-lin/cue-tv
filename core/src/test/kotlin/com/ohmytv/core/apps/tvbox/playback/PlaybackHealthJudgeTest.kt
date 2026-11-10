package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.playback.SourceSkipReason

import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackHealthJudgeTest {

    @Test
    fun `单一黑屏截图信号不足以判定失败`() {
        val assessment = PlaybackHealthJudge.assess(
            screenshotBlack = true,
            uiHasContent = true,
            mediaState = PlaybackState.PLAYING,
        )

        assertFalse(assessment.failed)
        assertEquals(setOf(PlaybackHealthSignal.BLACK_SCREENSHOT), assessment.signals)
    }

    @Test
    fun `黑屏截图加媒体无播放判定失败`() {
        val assessment = PlaybackHealthJudge.assess(
            screenshotBlack = true,
            uiHasContent = true,
            mediaState = PlaybackState.IDLE,
        )

        assertTrue(assessment.failed)
        assertEquals(SourceSkipReason.BLACK_SCREEN, assessment.reason)
        assertEquals(
            setOf(PlaybackHealthSignal.BLACK_SCREENSHOT, PlaybackHealthSignal.NO_PLAYBACK),
            assessment.signals,
        )
    }

    @Test
    fun `媒体状态未知不算无播放信号`() {
        val assessment = PlaybackHealthJudge.assess(
            screenshotBlack = true,
            uiHasContent = true,
            mediaState = PlaybackState.UNKNOWN,
        )

        assertFalse(assessment.failed)
        assertEquals(setOf(PlaybackHealthSignal.BLACK_SCREENSHOT), assessment.signals)
    }

    @Test
    fun `黑屏截图加空 UI 树判定失败`() {
        val assessment = PlaybackHealthJudge.assess(
            screenshotBlack = true,
            uiHasContent = false,
            mediaState = null,
        )

        assertTrue(assessment.failed)
        assertEquals(SourceSkipReason.BLACK_SCREEN, assessment.reason)
    }

    @Test
    fun `没有截图时媒体无播放加空 UI 树判定失败`() {
        val assessment = PlaybackHealthJudge.assess(
            screenshotBlack = null,
            uiHasContent = false,
            mediaState = PlaybackState.IDLE,
        )

        assertTrue(assessment.failed)
        assertEquals(SourceSkipReason.NO_PLAYBACK, assessment.reason)
    }

    @Test
    fun `媒体状态为播放中或暂停时不因黑屏截图判定失败`() {
        assertFalse(
            PlaybackHealthJudge.assess(true, uiHasContent = true, mediaState = PlaybackState.PLAYING)
                .failed,
        )
        assertFalse(
            PlaybackHealthJudge.assess(true, uiHasContent = true, mediaState = PlaybackState.PAUSED)
                .failed,
        )
        assertFalse(
            PlaybackHealthJudge.assess(true, uiHasContent = true, mediaState = PlaybackState.BUFFERING)
                .failed,
        )
    }

    @Test
    fun `没有媒体状态和截图时单一空 UI 信号不判定失败`() {
        val assessment = PlaybackHealthJudge.assess(
            screenshotBlack = null,
            uiHasContent = false,
            mediaState = null,
        )

        assertFalse(assessment.failed)
    }

    @Test
    fun `UI 树有播放器或有效文本时视为有内容`() {
        assertTrue(
            PlaybackHealthJudge.hasMeaningfulUi(
                observation = realDetailObservation(playerVisible = true),
                playerVisible = true,
            ),
        )
        assertTrue(
            PlaybackHealthJudge.hasMeaningfulUi(
                observation = realDetailObservation(),
                playerVisible = false,
            ),
        )
        assertFalse(
            PlaybackHealthJudge.hasMeaningfulUi(
                observation = Observation(),
                playerVisible = false,
            ),
        )
    }

    @Test
    fun `只有播放地址文本的 UI 树不算有效内容`() {
        val observation = Observation(
            nodes = listOf(
                fixtureNode(
                    nodeId = "0.0",
                    text = "https://example.test/secret/index.m3u8?token=hidden",
                    resourceId = "com.huawei.himovceie:id/tvPlayUrl",
                ),
            ),
        )

        assertFalse(
            PlaybackHealthJudge.hasMeaningfulUi(observation, playerVisible = false),
        )
    }
}
