package com.ohmytv.agent

import android.content.Context
import com.ohmytv.agent.accessibility.TvAccessibilityService
import com.ohmytv.agent.settings.AndroidAppPackageProvider
import com.ohmytv.core.device.ShizukuState
import com.ohmytv.core.net.LanIpProvider
import com.ohmytv.core.settings.AppPackageProvider
import com.ohmytv.core.settings.SettingsRepository
import com.ohmytv.core.settings.TargetAppDetector
import com.ohmytv.core.settings.llmConfigSummary
import com.ohmytv.core.status.RuntimeStatus
import com.ohmytv.core.status.RuntimeStatusProvider
import com.ohmytv.server.TvAgentController

/**
 * 把 Android 层的 Shizuku、无障碍、包名、网络和任务状态汇总为自检快照。
 *
 * 主构造器只依赖可替换的纯接口，便于 JVM 测试；Android 构造器负责绑定真实实现。
 * [controllerProvider] 延迟读取运行时单例，避免初始化顺序循环依赖。
 */
class AndroidRuntimeStatusProvider(
    private val packageProvider: AppPackageProvider,
    private val accessibilityEnabledProvider: () -> Boolean,
    private val settingsRepository: SettingsRepository,
    private val controllerProvider: () -> TvAgentController?,
    private val shizukuStateProvider: () -> ShizukuState?,
    private val lanIpProvider: LanIpProvider,
    private val serverRunningProvider: () -> Boolean,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : RuntimeStatusProvider {

    constructor(
        context: Context,
        settingsRepository: SettingsRepository,
        controllerProvider: () -> TvAgentController?,
        shizukuStateProvider: () -> ShizukuState?,
        lanIpProvider: LanIpProvider,
        serverRunningProvider: () -> Boolean,
    ) : this(
        packageProvider = AndroidAppPackageProvider(context.packageManager),
        accessibilityEnabledProvider = { TvAccessibilityService.current() != null },
        settingsRepository = settingsRepository,
        controllerProvider = controllerProvider,
        shizukuStateProvider = shizukuStateProvider,
        lanIpProvider = lanIpProvider,
        serverRunningProvider = serverRunningProvider,
    )

    override fun snapshot(): RuntimeStatus {
        val detection = TargetAppDetector.detect(packageProvider)
        val summary = settingsRepository.llmConfigSummary()
        val controller = runCatching { controllerProvider() }.getOrNull()
        val shizuku = shizukuStateProvider()
        val task = controller?.taskStatus?.value
        return RuntimeStatus(
            shizukuState = shizuku?.name?.lowercase(),
            accessibilityEnabled = accessibilityEnabledProvider(),
            targetAppDetected = detection.detected,
            targetAppPackageName = detection.packageName,
            targetAppVersion = detection.versionName,
            targetAppActivePackageName = controller?.config?.targetPackageName,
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
