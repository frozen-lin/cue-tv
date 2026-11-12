package com.ohmytv.agent.accessibility

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import com.ohmytv.core.status.SecureSettings

/**
 * 通过 WRITE_SECURE_SETTINGS 直接读写安全设置。
 *
 * 该权限只能由 adb 授予；未授予时 [canWrite] 返回 false，调用方回退 Shizuku。
 */
class AndroidSecureSettings(private val context: Context) : SecureSettings {

    override fun canWrite(): Boolean = context.checkSelfPermission(
        Manifest.permission.WRITE_SECURE_SETTINGS,
    ) == PackageManager.PERMISSION_GRANTED

    override fun read(key: String): String? = runCatching {
        Settings.Secure.getString(context.contentResolver, key)
    }.getOrNull()

    override fun write(key: String, value: String): Boolean = runCatching {
        Settings.Secure.putString(context.contentResolver, key, value)
    }.getOrDefault(false)
}
