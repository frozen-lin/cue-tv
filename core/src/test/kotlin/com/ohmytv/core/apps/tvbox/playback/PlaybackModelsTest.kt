package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.playback.PlaybackConfig
import com.ohmytv.core.playback.PlaybackProgress
import com.ohmytv.core.playback.PlaybackRequest
import com.ohmytv.core.playback.PlaybackResult
import com.ohmytv.core.playback.PlaybackStep

import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.MediaState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackModelsTest {

    @Test
    fun `播放配置拒绝非法的超时与轮询参数`() {
        assertFailsWith<IllegalArgumentException> { PlaybackConfig(detailTimeoutMs = 0) }
        assertFailsWith<IllegalArgumentException> { PlaybackConfig(verifyTimeoutMs = 0) }
        assertFailsWith<IllegalArgumentException> { PlaybackConfig(pollIntervalMs = 0) }
        assertFailsWith<IllegalArgumentException> { PlaybackConfig(screenshotIntervalMs = 0) }
        assertFailsWith<IllegalArgumentException> { PlaybackConfig(fullscreenTimeoutMs = 0) }
        assertFailsWith<IllegalArgumentException> { PlaybackConfig(overallTimeoutMs = 0) }
        assertFailsWith<IllegalArgumentException> { PlaybackConfig(maxConsecutiveObservationErrors = 0) }
    }

    @Test
    fun `播放配置允许自定义合法参数`() {
        val config = PlaybackConfig(
            detailTimeoutMs = 1_000L,
            verifyTimeoutMs = 2_000L,
            pollIntervalMs = 100L,
            fullscreenTimeoutMs = 500L,
            overallTimeoutMs = 10_000L,
            maxConsecutiveObservationErrors = 2,
        )

        assertEquals(1_000L, config.detailTimeoutMs)
        assertEquals(2, config.maxConsecutiveObservationErrors)
    }

    @Test
    fun `播放模型默认值保持不可变且可用于空结果`() {
        val request = PlaybackRequest()
        assertEquals(1, request.episode)
        assertTrue(request.fullscreen)
        assertEquals(null, request.keyword)

        val result = PlaybackResult(success = false, step = PlaybackStep.SEARCHING)
        assertFalse(result.success)
        assertEquals(MediaState(), result.mediaState)
        assertTrue(result.warnings.isEmpty())

        val snapshot = PlaybackUiSnapshot()
        assertFalse(snapshot.detailVisible)
        assertFalse(snapshot.playerVisible)
        assertFalse(snapshot.fullscreen)
        assertTrue(snapshot.episodes.isEmpty())

        val episode = EpisodeEntry(
            index = 1,
            label = "第 1 集",
            nodeId = "0.2.0",
            bounds = Bounds(0, 0, 10, 10),
        )
        assertEquals(1, episode.index)
        assertEquals(Bounds(0, 0, 10, 10), episode.bounds)

        val progress = PlaybackProgress(step = PlaybackStep.DONE, episode = 1)
        assertEquals(PlaybackStep.DONE, progress.step)
        assertEquals(1, progress.episode)
    }
}
