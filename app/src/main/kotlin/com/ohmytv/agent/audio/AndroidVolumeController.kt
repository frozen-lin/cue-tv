package com.ohmytv.agent.audio

import android.content.Context
import android.media.AudioManager
import com.ohmytv.core.device.ActionResult
import com.ohmytv.core.device.VolumeController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 用系统音频接口设置媒体音量。
 *
 * Agent 侧统一使用 0..100 的百分比，这里换算成设备的音量档位；
 * 需要 `MODIFY_AUDIO_SETTINGS` 普通权限，见 AndroidManifest。
 */
class AndroidVolumeController(context: Context) : VolumeController {

    private val audioManager: AudioManager? =
        context.applicationContext.getSystemService(AudioManager::class.java)

    override suspend fun setVolume(level: Int): ActionResult = withContext(Dispatchers.IO) {
        val manager = audioManager
            ?: return@withContext ActionResult(success = false, error = "系统音频服务不可用")
        val max = runCatching { manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }
            .getOrDefault(0)
        if (max <= 0) {
            return@withContext ActionResult(success = false, error = "媒体音量档位不可用")
        }
        val target = (max * (level.coerceIn(0, 100) / 100.0)).roundToInt().coerceIn(0, max)
        runCatching {
            manager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }.fold(
            onSuccess = { ActionResult(success = true) },
            onFailure = { ActionResult(success = false, error = "设置音量失败：${it.message ?: "未知错误"}") },
        )
    }
}
