package com.ohmytv.core.agent.tools.device

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.LaunchTracker
import com.ohmytv.core.agent.tools.actionResult
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.failure
import com.ohmytv.core.agent.tools.putString
import com.ohmytv.core.agent.tools.stringOrNull
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.EmptyInstalledAppsProvider
import com.ohmytv.core.device.InstalledAppsProvider
import com.ohmytv.core.device.LaunchableApp
import com.ohmytv.core.device.Observation
import com.ohmytv.core.llm.LlmTool
import kotlinx.serialization.json.JsonObject

/**
 * 启动应用。
 *
 * 支持按用户口语化的应用名解析包名，并在启动后核对前台包名：
 * 只有前台确实是目标应用才算成功，避免把失败启动描述成完成。
 */
internal class LaunchAppTool(
    private val device: DeviceGateway,
    private val deniedLaunchPackages: Set<String>,
    private val installedApps: InstalledAppsProvider = EmptyInstalledAppsProvider,
    private val launches: LaunchTracker = LaunchTracker(),
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val appName = arguments.stringOrNull("appName")?.trim()?.takeIf { it.isNotEmpty() }
        val explicitPackage = arguments.stringOrNull("packageName")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val packageName = when {
            explicitPackage != null -> explicitPackage
            appName != null -> when (val resolution = resolveByName(appName, installedApps.apps())) {
                is Resolution.Found -> resolution.packageName
                is Resolution.Ambiguous -> return failure(NAME, ambiguousMessage(appName, resolution.candidates))
                Resolution.NotFound -> return failure(NAME, notFoundMessage(appName, installedApps.apps()))
            }

            else -> return failure(NAME, "缺少 appName 或 packageName")
        }
        if (packageName in deniedLaunchPackages) {
            return failure(NAME, "包名在黑名单内：$packageName")
        }
        val result = device.launchApp(packageName)
        if (!result.success) {
            return actionResult(NAME, false, result.error ?: "启动 $packageName 失败")
        }
        val foreground = confirmForeground(packageName)
        if (foreground != null && foreground != packageName) {
            return actionResult(NAME, false, "启动 $packageName 后前台实际是 $foreground，目标未达成")
        }
        launches.record(packageName)
        val label = appLabel(packageName, installedApps.apps())
        return actionResult(
            NAME,
            true,
            if (foreground == packageName) "已启动 $label" else "已启动 $label，但未能确认前台应用",
        )
    }

    /** 启动后给系统一点时间完成切换，再核对一次前台包名。 */
    private suspend fun confirmForeground(packageName: String): String? {
        val first = device.foregroundPackage()
        if (first == packageName) {
            return first
        }
        // 应用切换有延迟，首读可能是旧包名或读不到，等一次再确认。
        device.waitFor(FOREGROUND_RECHECK_MS)
        return device.foregroundPackage() ?: first
    }

    private fun resolveByName(query: String, apps: List<LaunchableApp>): Resolution {
        val normalized = normalize(query)
        val exact = apps.filter { normalize(it.displayName) == normalized }
        if (exact.size == 1) {
            return Resolution.Found(exact.first().packageName)
        }
        if (exact.size > 1) {
            return Resolution.Ambiguous(exact)
        }
        val partial = apps.filter { normalize(it.displayName).contains(normalized) }
        return when {
            partial.size == 1 -> Resolution.Found(partial.first().packageName)
            partial.isEmpty() -> Resolution.NotFound
            else -> Resolution.Ambiguous(partial)
        }
    }

    private fun normalize(text: String): String = text
        .trim()
        .lowercase()
        .replace(" ", "")
        .removeSuffix("tv")
        .removeSuffix("电视版")

    private fun ambiguousMessage(query: String, candidates: List<LaunchableApp>): String {
        val listed = candidates.take(MAX_CANDIDATES).joinToString("、") { appLabel(it.packageName, candidates) }
        return "应用名「$query」匹配到多个应用：$listed；请用 packageName 指定"
    }

    private fun notFoundMessage(query: String, apps: List<LaunchableApp>): String {
        if (apps.isEmpty()) {
            return "应用名「$query」无法解析：当前没有可用的已安装应用清单，请改用 packageName"
        }
        val sample = apps.take(MAX_CANDIDATES).joinToString("、") { it.displayName }
        return "应用名「$query」没有匹配的已安装应用；已知应用示例：$sample"
    }

    private fun appLabel(packageName: String, apps: List<LaunchableApp>): String {
        val displayName = apps.firstOrNull { it.packageName == packageName }?.displayName
        return displayName?.let { "$it（$packageName）" } ?: packageName
    }

    private sealed interface Resolution {
        data class Found(val packageName: String) : Resolution
        data class Ambiguous(val candidates: List<LaunchableApp>) : Resolution
        data object NotFound : Resolution
    }

    companion object {
        const val NAME = "launch_app"

        /** 启动后等待前台应用切换的时间。 */
        private const val FOREGROUND_RECHECK_MS: Long = 800L
        private const val MAX_CANDIDATES: Int = 5

        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "启动应用。用户说应用名时填 appName，已知包名时填 packageName。",
        ) {
            putString("appName", "应用显示名，例如 云视听、哔哩哔哩")
            putString("packageName", "应用包名，已知时优先使用")
        }
    }
}
