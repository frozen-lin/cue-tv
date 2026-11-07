package com.ohmytv.agent.shizuku

import android.content.Context
import android.media.AudioManager

/** 直接读取媒体音量，避免解析 `dumpsys audio`。 */
class AndroidVolumeReader(context: Context) {
    private val audioManager: AudioManager? =
        context.applicationContext.getSystemService(AudioManager::class.java)

    fun read(): Int? = runCatching {
        audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC)
    }.getOrNull()?.takeIf { it >= 0 }
}
