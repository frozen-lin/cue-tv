package com.ohmytv.testkit

import com.ohmytv.core.settings.LlmSettings
import com.ohmytv.core.settings.SettingsRepository
import com.ohmytv.core.status.RuntimeStatus
import com.ohmytv.core.status.RuntimeStatusProvider

/** 内存配置仓库，用于 JVM 测试和不需要 Android 存储的场景。 */
class InMemorySettingsRepository(initial: LlmSettings? = null) : SettingsRepository {
    private var settings: LlmSettings? = initial

    override fun loadLlmSettings(): LlmSettings? = settings

    override fun saveLlmSettings(settings: LlmSettings) {
        this.settings = settings
    }

    override fun clearLlmSettings() {
        settings = null
    }
}

/** 可修改的运行时状态提供者，用于配置与状态接口测试。 */
class FakeRuntimeStatusProvider(
    var status: RuntimeStatus = RuntimeStatus(),
) : RuntimeStatusProvider {
    override fun snapshot(): RuntimeStatus = status
}
