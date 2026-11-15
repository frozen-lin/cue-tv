package com.ohmytv.core.status

import com.ohmytv.core.device.ShizukuState

/**
 * 按 `canWrite → Shizuku ready → Manual` 三段回退选择无障碍启用实现。
 *
 * 选择逻辑不依赖 Android 框架，具体实现由 app 层注入，便于 JVM 单测覆盖回退顺序。
 */
object AccessibilityEnablerSelector {

    fun select(
        canWrite: Boolean,
        shizukuState: ShizukuState,
        direct: AccessibilityEnabler,
        shizuku: AccessibilityEnabler,
        manual: AccessibilityEnabler,
    ): AccessibilityEnabler = when {
        // 一次 adb 授权后电视重启仍可用，优先直接写安全设置。
        canWrite -> direct
        shizukuState.isReady() -> shizuku
        else -> manual
    }
}
