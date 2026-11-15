package com.ohmytv.agent.accessibility

import com.ohmytv.core.status.AccessibilityEnableResult
import com.ohmytv.core.status.AccessibilityEnabler
import kotlinx.coroutines.delay

/**
 * 写入安全设置后等待无障碍服务连接的公共逻辑。
 *
 * 子类只负责写入方式，连接确认与失败提示保持一致，避免三种实现各自轮询。
 */
abstract class ServiceWaitingAccessibilityEnabler(
    private val serviceConnectedProvider: () -> Boolean,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val maxWaitMillis: Long = DEFAULT_MAX_WAIT_MILLIS,
) : AccessibilityEnabler {

    protected suspend fun waitForService(method: String): AccessibilityEnableResult {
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

    internal companion object {
        const val DEFAULT_MAX_WAIT_MILLIS: Long = 5_000L
        const val POLL_INTERVAL_MS: Long = 250L
        const val METHOD_DIRECT: String = "direct"
        const val METHOD_SHIZUKU: String = "shizuku"
    }
}
