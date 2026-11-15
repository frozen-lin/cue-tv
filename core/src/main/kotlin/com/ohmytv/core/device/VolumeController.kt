package com.ohmytv.core.device

/**
 * 媒体音量控制。
 *
 * core 只定义契约，平台层用系统音频接口实现；[level] 为 0..100 的百分比，
 * 由实现换算成设备的音量档位。
 */
fun interface VolumeController {
    suspend fun setVolume(level: Int): ActionResult
}
