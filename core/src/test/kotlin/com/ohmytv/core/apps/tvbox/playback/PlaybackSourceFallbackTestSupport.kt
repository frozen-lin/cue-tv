package com.ohmytv.core.apps.tvbox.playback

import com.ohmytv.core.playback.PlaybackConfig
import com.ohmytv.core.search.SearchCard
import com.ohmytv.core.search.SearchOutcome
import com.ohmytv.core.search.SearchSource

import com.ohmytv.core.device.ActionResult
import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.DeviceStatus
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.PlaybackState
import com.ohmytv.core.device.Screenshot
import com.ohmytv.core.device.SwipeDirection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

abstract class PlaybackSourceFallbackTestSupport {
    protected val fallbackConfig = PlaybackConfig(
        detailTimeoutMs = 2_000L,
        verifyTimeoutMs = 1_200L,
        pollIntervalMs = 400L,
        fullscreenTimeoutMs = 1_000L,
        overallTimeoutMs = 20_000L,
        maxSources = 3,
        sourceAttemptTimeoutMs = 3_000L,
        fallbackOverallTimeoutMs = 30_000L,
        sourceFallbackEnabled = true,
    )

    protected fun successSearch() = com.ohmytv.core.search.SearchOutcome(
        success = true,
        resultCount = 3,
        totalSources = 32,
        cards = listOf(
            com.ohmytv.core.search.SearchCard("庆余年", "热播┃多线", "全36集", "0.2.0"),
        ),
        source = com.ohmytv.core.search.SearchSource.REMOTE,
    )
    protected class FastClock : com.ohmytv.core.time.Clock {
        private var current = 0L

        override fun nowMillis(): Long = current

        override suspend fun sleep(ms: Long) {
            current += ms
        }
    }
}
