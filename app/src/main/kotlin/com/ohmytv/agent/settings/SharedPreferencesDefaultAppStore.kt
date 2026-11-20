package com.ohmytv.agent.settings

import android.content.SharedPreferences
import com.ohmytv.core.apps.DefaultAppStore

/**
 * 用本地偏好保存 TV 全局唯一的默认应用选择。
 *
 * 与 LLM 档案共用 SharedPreferences 文件但键名独立；这里只存插件 id，
 * 是否安装由运行时检测决定，重置档案不会清掉用户的应用选择。
 */
class SharedPreferencesDefaultAppStore(
    private val store: SettingsStore,
) : DefaultAppStore {

    constructor(prefs: SharedPreferences) : this(SharedPreferencesSettingsStore(prefs))

    override fun load(): String? =
        store.getString(KEY_DEFAULT_APP)?.trim()?.takeIf { it.isNotEmpty() }

    override fun save(pluginId: String) {
        store.update(mapOf(KEY_DEFAULT_APP to pluginId.trim()), emptySet())
    }

    override fun clear() {
        store.update(emptyMap(), setOf(KEY_DEFAULT_APP))
    }

    internal companion object {
        const val KEY_DEFAULT_APP: String = "default_app_plugin_id_v1"
    }
}
