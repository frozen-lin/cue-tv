package com.ohmytv.core.device.shell

/**
 * 从 `dumpsys activity` / `dumpsys window` 输出中解析前台应用包名。
 *
 * 不同 Android 版本的输出格式差异较大，这里只提取最常见的两种标记：
 * `mResumedActivity: ActivityRecord{... u0 pkg/activity ...}` 与
 * `mCurrentFocus=Window{... pkg/activity}`。
 */
object ForegroundPackageParser {

    private val RESUMED = Regex("mResumedActivity:.*?\\bu\\d+\\s+([\\w.]+)/")
    private val FOCUSED = Regex("mCurrentFocus=Window\\{[^}]*?\\s([\\w.]+)/")
    private val FOCUSED_APP = Regex("mFocusedApp=.*?\\s([\\w.]+)/")

    fun parse(output: String): String? {
        val match = RESUMED.find(output) ?: FOCUSED.find(output) ?: FOCUSED_APP.find(output)
            ?: return null
        return match.groupValues[1].takeIf { it.isNotBlank() }
    }
}
