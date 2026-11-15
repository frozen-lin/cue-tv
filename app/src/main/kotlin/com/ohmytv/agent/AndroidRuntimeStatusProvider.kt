package com.ohmytv.agent

import com.ohmytv.agent.accessibility.TvAccessibilityService
import com.ohmytv.core.apps.ActiveAppPlugin
import com.ohmytv.core.device.ShizukuState
import com.ohmytv.core.net.LanIpProvider
import com.ohmytv.core.settings.SettingsRepository
import com.ohmytv.core.settings.llmConfigSummary
import com.ohmytv.core.status.KeepAliveStrategy
import com.ohmytv.core.status.RuntimeStatus
import com.ohmytv.core.status.RuntimeStatusProvider
import com.ohmytv.core.status.keepAliveModeValue
import com.ohmytv.server.TvAgentController

/**
 * 把 Android 层的 Shizuku、无障碍、包名、网络和任务状态汇总为自检快照。
 *
 * 目标应用检测结果由宿主在初始化时注入 [detectionProvider]，快照直接读取，
 * 避免每次轮询重复查询 PackageManager，也保证与运行时控制目标一致。
 * [controllerProvider] 延迟读取运行时单例，避免初始化顺序循环依赖。
 */
class AndroidRuntimeStatusProvider(
    private val detectionProvider: () -> ActiveAppPlugin?,
    private val accessibilityEnabledProvider: () -> Boolean,
    private val keepAliveStrategy: KeepAliveStrategy,
    private val settingsRepository: SettingsRepository,
    private val controllerProvider: () -> TvAgentController?,
    private val shizukuStateProvider: () -> ShizukuState?,
    private val lanIpProvider: LanIpProvider,
    private val serverRunningProvider: () -> Boolean,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : RuntimeStatusProvider {

    override fun snapshot(): RuntimeStatus {
        val activePlugin = runCatching { detectionProvider() }.getOrNull()
        val summary = settingsRepository.llmConfigSummary()
        val controller = runCatching { controllerProvider() }.getOrNull()
        val shizuku = shizukuStateProvider()
        val task = controller?.taskStatus?.value
        // 配置中的目标包来自同一检测结果；为空表示未检测到目标应用，显式降级。
        val configuredTarget = controller?.config?.targetPackageName?.takeIf { it.isNotBlank() }
        return RuntimeStatus(
            shizukuState = shizuku?.name?.lowercase(),
            accessibilityEnabled = accessibilityEnabledProvider(),
            keepAliveMode = keepAliveModeValue(keepAliveStrategy),
            targetAppDetected = activePlugin != null,
            targetAppPackageName = activePlugin?.packageName,
            targetAppDisplayName = activePlugin?.plugin?.displayName,
            targetAppVersion = activePlugin?.versionName,
            targetAppActivePackageName = configuredTarget ?: activePlugin?.packageName,
            tvIp = lanIpProvider.currentIpv4(),
            llmConfigured = summary.configured,
            llmMaskedApiKey = summary.maskedApiKey,
            llmBaseUrl = summary.baseUrl,
            llmModel = summary.model,
            agentAvailable = controller != null &&
                controller.llmClient != null &&
                controller.deviceGateway != null,
            taskState = task?.state ?: "idle",
            taskDetail = task?.detail,
            serverRunning = serverRunningProvider(),
            updatedAtMillis = clock(),
        )
    }
}
