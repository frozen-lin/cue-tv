package com.ohmytv.core.device

/** 解析 `dumpsys media_session` 输出中的播放状态。 */
object MediaSessionDumpParser {
    private const val SECTION_MARKER = "MediaSessionRecord{"
    private val STATE_PATTERN = Regex("state=PlaybackState \\{state=(\\d+)")
    private val POSITION_PATTERN = Regex("position=(-?\\d+)")
    private val DURATION_PATTERN = Regex("(?i)duration=(-?\\d+)")

    fun parse(dump: String, targetPackage: String? = null): MediaState {
        val section = selectSection(dump, targetPackage) ?: return unknown()
        val stateValue = STATE_PATTERN.find(section)?.groupValues?.get(1)?.toIntOrNull()
            ?: return unknown()
        return MediaState(
            playbackState = mapState(stateValue),
            positionMs = POSITION_PATTERN.find(section)
                ?.groupValues?.get(1)?.toLongOrNull()
                ?.takeIf { it >= 0 },
            durationMs = DURATION_PATTERN.find(section)
                ?.groupValues?.get(1)?.toLongOrNull()
                ?.takeIf { it >= 0 },
        )
    }

    private fun selectSection(dump: String, targetPackage: String?): String? {
        if (dump.isBlank()) {
            return null
        }
        val sections = dump.split(SECTION_MARKER).drop(1)
        if (sections.isEmpty()) {
            return null
        }
        if (targetPackage != null) {
            return sections.firstOrNull { it.contains(targetPackage) }
        }
        return sections.firstOrNull { STATE_PATTERN.containsMatchIn(it) }
    }

    private fun mapState(value: Int): PlaybackState = when (value) {
        0, 1 -> PlaybackState.IDLE
        2 -> PlaybackState.PAUSED
        3, 4, 5 -> PlaybackState.PLAYING
        6 -> PlaybackState.BUFFERING
        else -> PlaybackState.UNKNOWN
    }

    /**
     * 没有匹配的媒体会话或缺少 state 时返回 UNKNOWN。
     *
     * 许多使用 Surface 渲染的播放器不会创建 MediaSession；此时不能假定
     * 媒体处于空闲状态，否则会和黑屏截图一起被误判为真黑屏。
     */
    private fun unknown(): MediaState = MediaState(playbackState = PlaybackState.UNKNOWN)
}
