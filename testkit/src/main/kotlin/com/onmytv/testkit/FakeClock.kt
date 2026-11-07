package com.onmytv.testkit

import com.onmytv.core.time.Clock

/** 手动推进的假时钟。 */
class FakeClock(@Volatile private var currentMillis: Long = 0L) : Clock {
    override fun nowMillis(): Long = currentMillis

    override suspend fun sleep(ms: Long) {
        currentMillis += ms
    }

    fun advanceBy(ms: Long) {
        currentMillis += ms
    }
}
