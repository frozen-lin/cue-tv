package com.onmytv.server

import com.onmytv.core.time.Clock
import kotlinx.coroutines.delay

/** 生产环境时钟。 */
class RealClock : Clock {
    override fun nowMillis(): Long = System.currentTimeMillis()

    override suspend fun sleep(ms: Long) {
        delay(ms)
    }
}
