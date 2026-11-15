package com.ohmytv.agent.accessibility

import com.ohmytv.core.device.shell.ShellCommandTemplates
import com.ohmytv.core.device.shell.ShellRunner
import com.ohmytv.core.status.AccessibilityEnableResult
import com.ohmytv.core.status.AccessibilitySettings
import kotlinx.coroutines.delay

/**
 * 经 Shizuku 写安全设置启用无障碍服务。
 *
 * 由 [AccessibilityEnablerSelector] 在未授权直接写入但 Shizuku 就绪时选中。
 */
class ShizukuAccessibilityEnabler(
    private val componentName: String,
    private val shellRunner: ShellRunner,
    serviceConnectedProvider: () -> Boolean,
    sleep: suspend (Long) -> Unit = { delay(it) },
    clock: () -> Long = { System.currentTimeMillis() },
    maxWaitMillis: Long = ServiceWaitingAccessibilityEnabler.DEFAULT_MAX_WAIT_MILLIS,
) : ServiceWaitingAccessibilityEnabler(serviceConnectedProvider, sleep, clock, maxWaitMillis) {

    override suspend fun enable(): AccessibilityEnableResult {
        val existing = shellRunner
            .run(ShellCommandTemplates.getSecureSetting(AccessibilitySettings.ENABLED_SERVICES_KEY))
            .stdoutText()
            .trim()
        val merged = AccessibilitySettings.mergeService(existing, componentName)
        val putServices = shellRunner.run(
            ShellCommandTemplates.putSecureSetting(AccessibilitySettings.ENABLED_SERVICES_KEY, merged),
        )
        if (!putServices.success) {
            return AccessibilityEnableResult.Failure(
                "Shizuku 写入失败：${putServices.message ?: "未知错误"}",
            )
        }
        val putEnabled = shellRunner.run(
            ShellCommandTemplates.putSecureSetting(AccessibilitySettings.ACCESSIBILITY_ENABLED_KEY, "1"),
        )
        if (!putEnabled.success) {
            return AccessibilityEnableResult.Failure(
                "Shizuku 写入失败：${putEnabled.message ?: "未知错误"}",
            )
        }
        return waitForService(ServiceWaitingAccessibilityEnabler.METHOD_SHIZUKU)
    }
}
