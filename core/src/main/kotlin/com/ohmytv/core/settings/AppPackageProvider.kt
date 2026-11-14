package com.ohmytv.core.settings

/** 已安装应用的包名和版本，供插件注册表检测激活应用。 */
data class InstalledApp(
    val packageName: String,
    val versionName: String?,
    val versionCode: Long,
)

/** 包信息查询抽象；Android 实现使用 PackageManager，测试使用假实现。 */
interface AppPackageProvider {
    fun installedApp(packageName: String): InstalledApp?
}
