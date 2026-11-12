package com.ohmytv.core.status

/** 无障碍服务启用结果。 */
sealed interface AccessibilityEnableResult {
    /** 启用成功；[method] 为 direct 或 shizuku，供界面展示。 */
    data class Success(val method: String) : AccessibilityEnableResult

    /** 启用失败；[message] 为可直接展示给用户的提示。 */
    data class Failure(val message: String) : AccessibilityEnableResult
}

/**
 * 启用本应用无障碍服务的能力。
 *
 * 服务端只依赖该接口，具体实现由 Android 层注入。
 */
interface AccessibilityEnabler {
    suspend fun enable(): AccessibilityEnableResult
}
