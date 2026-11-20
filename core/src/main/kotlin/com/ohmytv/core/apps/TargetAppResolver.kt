package com.ohmytv.core.apps

/**
 * 本次任务的目标应用解析结果。
 *
 * [defaultAppId] 保留用户选择值，即使它尚未安装；[targetPlugin] 才是实际可用的应用。
 */
data class TargetAppResolution(
    val targetPlugin: ActiveAppPlugin? = null,
    val targetPackageName: String? = null,
    val targetDisplayName: String? = null,
    val defaultAppId: String? = null,
    val defaultAppInstalled: Boolean = false,
    val explicitAppId: String? = null,
)

/**
 * 默认应用与目标应用之间的纯 JVM 解析缝隙。
 *
 * 只匹配已安装插件的显示名与受控别名，不推断任意应用名；
 * 未显式命中时使用默认应用，默认应用缺失则按注册顺位回退第一个已安装插件。
 */
class TargetAppResolver {
    fun resolve(
        instruction: String,
        installed: List<ActiveAppPlugin>,
        defaultAppId: String?,
    ): TargetAppResolution {
        val explicit = installed.firstOrNull { active ->
            val names = listOf(active.plugin.displayName) + active.plugin.aliases
            names.any { name -> name.isNotBlank() && instruction.contains(name) }
        }
        if (explicit != null) {
            return TargetAppResolution(
                targetPlugin = explicit,
                targetPackageName = explicit.packageName,
                targetDisplayName = explicit.plugin.displayName,
                defaultAppId = defaultAppId ?: installed.firstOrNull()?.plugin?.id,
                defaultAppInstalled = installed.any { it.plugin.id == defaultAppId },
                explicitAppId = explicit.plugin.id,
            )
        }
        return resolveDefault(installed, defaultAppId)
    }

    /** 只按默认应用解析；供状态接口与装配期确定目标应用使用。 */
    fun resolveDefault(
        installed: List<ActiveAppPlugin>,
        defaultAppId: String?,
    ): TargetAppResolution {
        val installedDefault = installed.firstOrNull { it.plugin.id == defaultAppId }
        val effectiveId = defaultAppId ?: installed.firstOrNull()?.plugin?.id
        val target = installedDefault ?: installed.firstOrNull()
        return TargetAppResolution(
            targetPlugin = target,
            targetPackageName = target?.packageName,
            targetDisplayName = target?.plugin?.displayName,
            defaultAppId = effectiveId,
            defaultAppInstalled = target != null && (defaultAppId == null || installedDefault != null),
            explicitAppId = null,
        )
    }
}
