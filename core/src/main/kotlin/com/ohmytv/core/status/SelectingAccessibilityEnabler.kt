package com.ohmytv.core.status

import com.ohmytv.core.device.ShizukuState

/**
 * 每次调用都按当前能力重新选择无障碍启用实现。
 *
 * 装配时一次性选择会在 adb 授权或 Shizuku 就绪后仍命中 manual，导致「一键开启」重试无效。
 */
class SelectingAccessibilityEnabler(
    private val canWriteProvider: () -> Boolean,
    private val shizukuStateProvider: () -> ShizukuState,
    private val direct: AccessibilityEnabler,
    private val shizuku: AccessibilityEnabler,
    private val manual: AccessibilityEnabler,
) : AccessibilityEnabler {

    override suspend fun enable(): AccessibilityEnableResult =
        AccessibilityEnablerSelector.select(
            canWrite = canWriteProvider(),
            shizukuState = shizukuStateProvider(),
            direct = direct,
            shizuku = shizuku,
            manual = manual,
        ).enable()
}
