package com.ohmytv.agent.settings

import android.content.Context
import com.ohmytv.core.settings.LlmSettings
import com.ohmytv.core.settings.SettingsRepository

/**
 * 使用 Android Keystore 的 AES-256-GCM 保存 LLM 配置。
 *
 * - API Key 只以密文形式落盘，密钥由 Keystore 托管，不出现在 SharedPreferences。
 * - base_url 和 model 不含凭证，保存在普通 SharedPreferences。
 * - 兼容旧版本的明文 API Key：读取时自动加密迁移并删除明文。
 * - 解密失败或密钥永久失效时清除密文并删除 alias，提示用户重新填写。
 */
class EncryptedSettingsRepository(
    private val store: SettingsStore,
    private val cipher: SettingsCipher,
) : SettingsRepository {

    constructor(context: Context) : this(
        store = SharedPreferencesSettingsStore(
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        ),
        cipher = AndroidKeystoreSettingsCipher(),
    )

    override fun loadLlmSettings(): LlmSettings? {
        val baseUrl = store.getString(KEY_BASE_URL)?.trim().orEmpty()
        val model = store.getString(KEY_MODEL)?.trim().orEmpty()
        val apiKey = readApiKey()?.trim().orEmpty()
        if (baseUrl.isEmpty() || model.isEmpty() || apiKey.isEmpty()) {
            return null
        }
        return LlmSettings(baseUrl = baseUrl, apiKey = apiKey, model = model)
    }

    override fun saveLlmSettings(settings: LlmSettings) {
        val encrypted = runCatching { cipher.encrypt(settings.apiKey.trim()) }
            .getOrElse { error -> throw IllegalStateException("无法安全保存 API Key", error) }
        store.update(
            put = mapOf(
                KEY_BASE_URL to settings.baseUrl.trim(),
                KEY_MODEL to settings.model.trim(),
                KEY_API_KEY_ENCRYPTED to encrypted,
            ),
            remove = setOf(KEY_API_KEY_LEGACY_PLAIN),
        )
    }

    override fun clearLlmSettings() {
        store.clear()
    }

    private fun readApiKey(): String? {
        migrateLegacyPlaintext()
        val encrypted = store.getString(KEY_API_KEY_ENCRYPTED) ?: return null
        return runCatching { cipher.decrypt(encrypted) }
            .onFailure {
                // 密钥永久失效或密文损坏时清除密文，避免反复失败。
                cipher.reset()
                store.update(put = emptyMap(), remove = setOf(KEY_API_KEY_ENCRYPTED))
            }
            .getOrNull()
    }

    /** 旧版本曾把 API Key 明文写在同一个 SharedPreferences 中。 */
    private fun migrateLegacyPlaintext() {
        val legacy = store.getString(KEY_API_KEY_LEGACY_PLAIN) ?: return
        if (legacy.isBlank()) {
            store.update(put = emptyMap(), remove = setOf(KEY_API_KEY_LEGACY_PLAIN))
            return
        }
        val encrypted = runCatching { cipher.encrypt(legacy) }.getOrNull()
        if (encrypted == null) {
            // 加密不可用时删除明文，避免凭证继续以明文落盘。
            store.update(put = emptyMap(), remove = setOf(KEY_API_KEY_LEGACY_PLAIN))
            return
        }
        store.update(
            put = mapOf(KEY_API_KEY_ENCRYPTED to encrypted),
            remove = setOf(KEY_API_KEY_LEGACY_PLAIN),
        )
    }

    internal companion object {
        const val PREFS_NAME = "tv_agent_settings"
        const val KEY_BASE_URL = "llm_base_url"
        const val KEY_MODEL = "llm_model"
        const val KEY_API_KEY_ENCRYPTED = "llm_api_key_encrypted"
        const val KEY_API_KEY_LEGACY_PLAIN = "llm_api_key"
    }
}
