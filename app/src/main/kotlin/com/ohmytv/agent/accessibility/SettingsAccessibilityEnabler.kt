package com.ohmytv.agent.accessibility

import com.ohmytv.core.device.ShizukuState
import com.ohmytv.core.device.shell.ShellCommandTemplates
import com.ohmytv.core.device.shell.ShellRunner
import com.ohmytv.core.status.AccessibilityEnableResult
import com.ohmytv.core.status.AccessibilityEnabler
import com.ohmytv.core.status.AccessibilitySettings
import com.ohmytv.core.status.SecureSettings
import kotlinx.coroutines.delay

/**
 * 启用本应用无障碍服务。
 *
 * 优先直接写安全设置（需要 WRITE_SECURE_SETTINGS，一次 adb 授权后电视重启也能用）；
 * 未授权时回退 Shizuku 执行同样的安全设置写入。写入后轮询服务连接状态确认生效。
 */
class SettingsAccessibilityEnabler(
    private val componentName: String,
    private val secureSettings: SecureSettings,
    private val shellRunner: ShellRunner,
    private val shizukuStateProvider: () -> ShizukuState,
    private val serviceConnectedProvider: () -> Boolean,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val maxWaitMillis: Long = 5_000L,
) : AccessibilityEnabler {

    override suspend fun enable(): AccessibilityEnableResult {
        if (secureSettings.canWrite()) {
            val merged = AccessibilitySettings.mergeService(
                secureSettings.read(AccessibilitySettings.ENABLED_SERVICES_KEY),
                componentName,
            )
            val wrote = secureSettings.write(AccessibilitySettings.ENABLED_SERVICES_KEY, merged) &&
                secureSettings.write(AccessibilitySettings.ACCESSIBILITY_ENABLED_KEY, "1")
            return if (wrote) {
                waitForService(METHOD_DIRECT)
            } else {
                AccessibilityEnableResult.Failure("直接写入安全设置失败，请检查 WRITE_SECURE_SETTINGS 授权")
            }
        }
        if (shizukuStateProvider().isReady()) {
            return enableViaShizuku()
        }
        return AccessibilityEnableResult.Failure(guidance())
    }

    private suspend fun enableViaShizuku(): AccessibilityEnableResult {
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
        return waitForService(METHOD_SHIZUKU)
    }

    private suspend fun waitForService(method: String): AccessibilityEnableResult {
        val deadline = clock() + maxWaitMillis
        while (clock() < deadline) {
            if (serviceConnectedProvider()) {
                return AccessibilityEnableResult.Success(method)
            }
            sleep(POLL_INTERVAL_MS)
        }
        return AccessibilityEnableResult.Failure(
            "设置已写入，但无障碍服务未在 ${maxWaitMillis / 1000} 秒内连接，请在电视上确认无障碍开关",
        )
    }

    private fun guidance(): String {
        val packageName = componentName.substringBefore('/')
        return "无法启用无障碍服务。请在电脑上执行一次：\n" +
            "adb shell pm grant $packageName android.permission.WRITE_SECURE_SETTINGS\n" +
            "或先激活 Shizuku 后重试。"
    }

    private companion object {
        const val METHOD_DIRECT: String = "direct"
        const val METHOD_SHIZUKU: String = "shizuku"
        const val POLL_INTERVAL_MS: Long = 250L
    }
}
