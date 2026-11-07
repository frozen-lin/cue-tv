package com.ohmytv.core.playback

/**
 * Agent 调用确定性起播编排的窄接口。
 *
 * 生产环境包装 [PlaybackOrchestrator]，测试可以注入轻量假实现，
 * 避免 Agent 测试同时依赖完整的设备脚本。
 */
fun interface PlaybackRunner {
    suspend fun play(
        request: PlaybackRequest,
        isActive: () -> Boolean,
    ): PlaybackResult
}
