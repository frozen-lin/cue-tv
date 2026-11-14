package com.ohmytv.agent.settings

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.ohmytv.core.settings.ProfileCipher
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 配置值加解密抽象，便于在 JVM 测试中替换为假实现。 */
interface SettingsCipher : ProfileCipher

/** ASR 密钥使用独立别名，避免解密失败重置时连带失效 LLM 档案 Key。 */
internal const val ASR_KEY_ALIAS = "tv_agent_asr_key"

/**
 * Android Keystore 的 AES-256-GCM 实现。
 *
 * IV 由 Cipher 随机生成并和密文一起保存；密钥不可导出。
 */
class AndroidKeystoreSettingsCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : SettingsCipher {

    override fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    override fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        require(combined.size > IV_SIZE_BYTES) { "加密数据长度不正确" }
        val iv = combined.copyOfRange(0, IV_SIZE_BYTES)
        val ciphertext = combined.copyOfRange(IV_SIZE_BYTES, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    override fun reset() {
        runCatching {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            if (keyStore.containsAlias(keyAlias)) {
                keyStore.deleteEntry(keyAlias)
            }
        }
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(KEY_ALGORITHM, KEYSTORE_PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val DEFAULT_KEY_ALIAS = "tv_agent_llm_api_key"
        const val KEY_ALGORITHM = KeyProperties.KEY_ALGORITHM_AES
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_SIZE_BITS = 256
        const val IV_SIZE_BYTES = 12
        const val GCM_TAG_BITS = 128
    }
}

/** 配置键值存储抽象，便于在 JVM 测试中使用内存实现。 */
interface SettingsStore {
    fun getString(key: String): String?

    fun update(put: Map<String, String>, remove: Set<String>)

    fun clear()
}

/** SharedPreferences 实现；文件使用 MODE_PRIVATE，且应用已关闭 allowBackup。 */
class SharedPreferencesSettingsStore(
    private val prefs: SharedPreferences,
) : SettingsStore {

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun update(put: Map<String, String>, remove: Set<String>) {
        val editor = prefs.edit()
        put.forEach { (key, value) -> editor.putString(key, value) }
        remove.forEach { key -> editor.remove(key) }
        editor.apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }
}
