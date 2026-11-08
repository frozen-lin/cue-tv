package com.ohmytv.core.settings

import java.util.UUID

/**
 * 把旧的单份配置接口适配到「生效档案」。
 *
 * 现有 TV 设置页和 `/api/config` 继续读写当前生效档案；
 * 没有档案时保存会创建一份名为「默认配置」的档案。
 */
class ProfileBackedSettingsRepository(
    private val profiles: ProfileRepository,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) : SettingsRepository {

    @Synchronized
    override fun loadLlmSettings(): LlmSettings? =
        profiles.activeProfile()?.toLlmSettings()?.takeIf { it.isComplete() }

    @Synchronized
    override fun saveLlmSettings(settings: LlmSettings) {
        val active = profiles.activeProfile()
        val profile = LlmProfile(
            id = active?.id ?: idGenerator(),
            name = active?.name ?: DEFAULT_PROFILE_NAME,
            providerId = active?.providerId,
            endpoint = settings.baseUrl,
            apiKey = settings.apiKey,
            model = settings.model,
        )
        profiles.saveProfile(profile)
    }

    @Synchronized
    override fun clearLlmSettings() {
        profiles.listProfiles().forEach { profiles.deleteProfile(it.id) }
    }

    companion object {
        const val DEFAULT_PROFILE_NAME: String = "默认配置"
    }
}
