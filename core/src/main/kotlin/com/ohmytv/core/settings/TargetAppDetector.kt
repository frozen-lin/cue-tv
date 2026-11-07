package com.ohmytv.core.settings

/** 已安装应用的包名和版本，供首次使用自检展示。 */
data class InstalledApp(
    val packageName: String,
    val versionName: String?,
    val versionCode: Long,
)

/** 包信息查询抽象；Android 实现使用 PackageManager，测试使用假实现。 */
interface AppPackageProvider {
    fun installedApp(packageName: String): InstalledApp?
}

/** 影视仓检测结果。检测不到时不需要改代码，重新检测即可。 */
data class TargetAppDetection(
    val detected: Boolean,
    val packageName: String? = null,
    val versionName: String? = null,
    val versionCode: Long? = null,
    val checkedPackages: List<String> = emptyList(),
    val message: String,
)

/**
 * 运行时发现影视仓包名。
 *
 * 按候选顺序检查，已知包名 `com.huawei.himovceie` 排在最前；
 * 后续影视仓改名时只需补充候选列表或由设置页展示结果。
 */
object TargetAppDetector {
    val DEFAULT_CANDIDATES: List<String> = listOf(
        "com.huawei.himovceie",
        "com.github.tvbox.osc",
        "com.fongmi.android.tv",
    )

    fun detect(
        provider: AppPackageProvider,
        candidates: List<String> = DEFAULT_CANDIDATES,
    ): TargetAppDetection {
        val checked = candidates.map { it.trim() }.filter { it.isNotEmpty() }
        val installed = checked.firstNotNullOfOrNull { provider.installedApp(it) }
        if (installed == null) {
            return TargetAppDetection(
                detected = false,
                checkedPackages = checked,
                message = "未检测到影视仓（已检查：${checked.joinToString("、")}）。" +
                    "请确认影视仓已安装并重新检测；如果应用启动后才安装，请重启电视端应用以更新控制目标，无需修改代码。",
            )
        }
        val versionText = installed.versionName?.takeIf { it.isNotBlank() } ?: "版本未知"
        return TargetAppDetection(
            detected = true,
            packageName = installed.packageName,
            versionName = installed.versionName,
            versionCode = installed.versionCode,
            checkedPackages = checked,
            message = "已检测到影视仓：${installed.packageName}，$versionText",
        )
    }
}
