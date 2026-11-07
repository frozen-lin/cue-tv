package com.ohmytv.agent.settings

import android.content.pm.PackageManager
import android.os.Build
import com.ohmytv.core.settings.AppPackageProvider
import com.ohmytv.core.settings.InstalledApp

/** 使用 PackageManager 查询已安装影视仓的包名和版本。 */
class AndroidAppPackageProvider(
    private val packageManager: PackageManager,
) : AppPackageProvider {

    override fun installedApp(packageName: String): InstalledApp? = runCatching {
        @Suppress("DEPRECATION")
        val info = packageManager.getPackageInfo(packageName, 0)
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        InstalledApp(
            packageName = info.packageName,
            versionName = info.versionName,
            versionCode = versionCode,
        )
    }.getOrNull()
}
