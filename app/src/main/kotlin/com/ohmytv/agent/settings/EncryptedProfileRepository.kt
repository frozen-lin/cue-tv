package com.ohmytv.agent.settings

import com.ohmytv.core.settings.DefaultProfileRepository
import com.ohmytv.core.settings.ProfileCipher
import com.ohmytv.core.settings.ProfileRepository
import com.ohmytv.core.settings.ProfileStore

/**
 * Android 端的档案仓库：SharedPreferences 保存档案列表，Android Keystore 加密每份 Key。
 *
 * 具体存储和密钥实现由调用方注入，便于在 JVM 测试中替换。
 */
class EncryptedProfileRepository(
    store: ProfileStore,
    cipher: ProfileCipher,
) : ProfileRepository by DefaultProfileRepository(store, cipher) {
    internal companion object {
        const val PREFS_NAME: String = "tv_agent_settings"
    }
}
