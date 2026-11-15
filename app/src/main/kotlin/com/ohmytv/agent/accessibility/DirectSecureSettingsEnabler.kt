package com.ohmytv.agent.accessibility

import com.ohmytv.core.status.AccessibilityEnableResult
import com.ohmytv.core.status.AccessibilitySettings
import com.ohmytv.core.status.SecureSettings
import kotlinx.coroutines.delay

/**
 * 直接写安全设置启用无障碍服务。
 *
 * 需要 WRITE_SECURE_SETTINGS，一次 adb 授权后电视重启仍可用；
 * 由 [AccessibilityEnablerSelector] 在 canWrite 时选中。
 */
class DirectSecureSettingsEnabler(
    private val componentName: String,
    private val secureSettings: SecureSettings,
    serviceConnectedProvider: () -> Boolean,
    sleep: suspend (Long) -> Unit = { delay(it) },
    clock: () -> Long = { System.currentTimeMillis() },
    maxWaitMillis: Long = ServiceWaitingAccessibilityEnabler.DEFAULT_MAX_WAIT_MILLIS,
) : ServiceWaitingAccessibilityEnabler(serviceConnectedProvider, sleep, clock, maxWaitMillis) {

    override suspend fun enable(): AccessibilityEnableResult {
        val merged = AccessibilitySettings.mergeService(
            secureSettings.read(AccessibilitySettings.ENABLED_SERVICES_KEY),
            componentName,
        )
        val wrote = secureSettings.write(AccessibilitySettings.ENABLED_SERVICES_KEY, merged) &&
            secureSettings.write(AccessibilitySettings.ACCESSIBILITY_ENABLED_KEY, "1")
        return if (wrote) {
            waitForService(ServiceWaitingAccessibilityEnabler.METHOD_DIRECT)
        } else {
            AccessibilityEnableResult.Failure("直接写入安全设置失败，请检查 WRITE_SECURE_SETTINGS 授权")
        }
    }
}
