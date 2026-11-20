package com.ohmytv.core.apps

/**
 * 默认应用的持久化边界。
 *
 * 只保存用户选择的插件 id；是否安装由当前检测结果决定，不写进偏好。
 * 实现不进入 LLM 配置档案，生产由 app 层用本地偏好实现。
 */
interface DefaultAppStore {
    fun load(): String?

    fun save(pluginId: String)

    fun clear()

    /** 进程内实现：仅用于 JVM 测试与默认服务器装配。 */
    class InMemory : DefaultAppStore {
        @Volatile
        private var pluginId: String? = null

        override fun load(): String? = pluginId

        override fun save(pluginId: String) {
            this.pluginId = pluginId
        }

        override fun clear() {
            pluginId = null
        }
    }
}
