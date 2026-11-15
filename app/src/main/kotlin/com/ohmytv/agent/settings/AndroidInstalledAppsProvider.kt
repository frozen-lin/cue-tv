package com.ohmytv.agent.settings

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.ohmytv.core.device.InstalledAppsProvider
import com.ohmytv.core.device.LaunchableApp

/**
 * 用 PackageManager 查询可启动应用，供 Agent 按口语化名称启动。
 *
 * 只返回桌面可见的应用，避免把系统组件暴露给模型；本应用自身与黑名单
 * 包名默认排除，防止 Agent 打开自己的设置页或执行被禁止的启动。
 */
class AndroidInstalledAppsProvider(
    private val context: Context,
    private val excludedPackages: Set<String> = emptySet(),
) : InstalledAppsProvider {

    override fun apps(): List<LaunchableApp> = runCatching {
        val packageManager = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(0L),
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(intent, 0)
        }
        val ownPackage = context.packageName
        resolved.mapNotNull { info ->
            val packageName = info.activityInfo?.packageName ?: return@mapNotNull null
            if (packageName == ownPackage || packageName in excludedPackages) {
                return@mapNotNull null
            }
            val label = runCatching { info.loadLabel(packageManager)?.toString() }
                .getOrNull()
                ?.trim()
                .orEmpty()
            LaunchableApp(
                displayName = label.ifEmpty { packageName },
                packageName = packageName,
            )
        }
            .distinctBy { it.packageName }
            .sortedBy { it.displayName }
    }.getOrDefault(emptyList())
}
