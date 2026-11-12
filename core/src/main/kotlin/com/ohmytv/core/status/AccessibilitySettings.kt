package com.ohmytv.core.status

/** 无障碍相关安全设置项的键名与组件列表合并逻辑。 */
object AccessibilitySettings {
    const val ENABLED_SERVICES_KEY: String = "enabled_accessibility_services"
    const val ACCESSIBILITY_ENABLED_KEY: String = "accessibility_enabled"

    /**
     * 把本应用组件并入已启用列表。
     *
     * 保留其他已启用的无障碍服务，按组件名去重，避免覆盖系统原有配置。
     */
    fun mergeService(existing: String?, component: String): String {
        val parts = existing
            ?.split(':')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        return (parts + component).distinct().joinToString(":")
    }
}
