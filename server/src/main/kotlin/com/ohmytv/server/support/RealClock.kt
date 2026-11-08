package com.ohmytv.server.support

import com.ohmytv.core.time.Clock
import kotlinx.coroutines.delay

/** 生产环境时钟。 */
class RealClock : Clock {
    override fun nowMillis(): Long = System.currentTimeMillis()

    override suspend fun sleep(ms: Long) {
        delay(ms)
    }
}
