package com.ohmytv.core.apps.tvbox.playback

import kotlinx.coroutines.CancellationException

/** 控制权被接管或连接断开时取消编排，避免旧连接继续操作电视。 */
internal fun ensureActive(isActive: () -> Boolean) {
    if (!isActive()) {
        throw CancellationException("播放控制权已失效")
    }
}
