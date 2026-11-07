package com.ohmytv.core.time

/** 可注入的时钟，便于测试超时和令牌过期。 */
interface Clock {
    fun nowMillis(): Long

    suspend fun sleep(ms: Long)
}
