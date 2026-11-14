package com.ohmytv.core.status

/** TV 端与手机网页共用的运行时自检快照。 */
data class RuntimeStatus(
    val shizukuState: String? = null,
    val accessibilityEnabled: Boolean = false,
    val targetAppDetected: Boolean = false,
    val targetAppPackageName: String? = null,
    /** 激活插件的显示名；未激活时为空，展示层回退“目标应用”。 */
    val targetAppDisplayName: String? = null,
    val targetAppVersion: String? = null,
    /** 当前 Agent/控制层实际使用的目标包名，可能因启动时检测结果而不同。 */
    val targetAppActivePackageName: String? = null,
    val tvIp: String? = null,
    val llmConfigured: Boolean = false,
    val llmMaskedApiKey: String? = null,
    val llmBaseUrl: String? = null,
    val llmModel: String? = null,
    val agentAvailable: Boolean = false,
    val taskState: String = "idle",
    val taskDetail: String? = null,
    val serverRunning: Boolean = false,
    val updatedAtMillis: Long = 0L,
)

/** 由 Android 层实现，把 Shizuku、无障碍、包名和网络状态汇总给服务器。 */
interface RuntimeStatusProvider {
    fun snapshot(): RuntimeStatus
}

enum class StatusLevel {
    OK,
    WARN,
    ERROR,
    INFO,
}

data class StatusItem(
    val label: String,
    val value: String,
    val level: StatusLevel,
)

/**
 * 把运行时快照转换成设置页的展示条目。
 *
 * 纯函数实现，TV 设置页和 JVM 测试共用同一套文案与状态判定。
 */
object SettingsStatusPresenter {
    private const val ACTIVATION_COMMAND =
        "adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh\n" +
            "若没有 start.sh，改用：\n" +
            "adb shell /data/app/moe.shizuku.privileged.api-*/lib/arm/libshizuku.so"

    fun present(status: RuntimeStatus): List<StatusItem> = listOf(
        StatusItem("Shizuku", shizukuValue(status), shizukuLevel(status)),
        StatusItem(
            label = "无障碍",
            value = if (status.accessibilityEnabled) {
                "已启用"
            } else {
                "未启用，请在系统设置中开启无障碍服务"
            },
            level = if (status.accessibilityEnabled) StatusLevel.OK else StatusLevel.WARN,
        ),
        StatusItem(targetAppLabel(status), targetAppValue(status), targetAppLevel(status)),
        StatusItem("电视 IP", status.tvIp ?: "未获取到局域网 IP，请检查网络连接", ipLevel(status)),
        StatusItem("LLM 配置", llmValue(status), llmLevel(status)),
        StatusItem(
            label = "Agent",
            value = if (status.agentAvailable) {
                "可用"
            } else {
                "不可用（需要 LLM 配置和设备控制通道）"
            },
            level = if (status.agentAvailable) StatusLevel.OK else StatusLevel.ERROR,
        ),
        StatusItem(
            label = "服务",
            value = if (status.serverRunning) "运行中" else "未运行",
            level = if (status.serverRunning) StatusLevel.OK else StatusLevel.WARN,
        ),
        StatusItem("当前任务", taskValue(status), StatusLevel.INFO),
    )

    private fun shizukuLevel(status: RuntimeStatus): StatusLevel =
        if (status.shizukuState?.lowercase() == "ready") StatusLevel.OK else StatusLevel.WARN

    private fun shizukuValue(status: RuntimeStatus): String {
        val label = shizukuLabel(status.shizukuState)
        if (status.shizukuState?.lowercase() == "ready") {
            return label
        }
        val ip = status.tvIp ?: "<电视IP>"
        return "$label\n重新激活：\nadb connect $ip:5555\n$ACTIVATION_COMMAND"
    }

    private fun shizukuLabel(state: String?): String = when (state?.lowercase()) {
        "ready" -> "可用"
        "not_installed" -> "未安装"
        "not_running" -> "未运行"
        "unauthorized" -> "未授权"
        "binder_dead" -> "连接已断开"
        "unsupported" -> "系统不支持"
        "detecting", null -> "检测中"
        else -> state
    }

    private fun targetAppLevel(status: RuntimeStatus): StatusLevel = when {
        !status.targetAppDetected -> StatusLevel.ERROR
        isTargetMismatch(status) -> StatusLevel.WARN
        else -> StatusLevel.OK
    }

    private fun targetAppLabel(status: RuntimeStatus): String =
        status.targetAppDisplayName?.takeIf { it.isNotBlank() } ?: "目标应用"

    private fun targetAppValue(status: RuntimeStatus): String {
        if (!status.targetAppDetected) {
            val active = status.targetAppActivePackageName
                ?.takeIf { it.isNotBlank() }
                ?.let { "\n当前回退控制目标：$it" }
                .orEmpty()
            return "未检测到${targetAppLabel(status)}，请确认已安装后重新检测$active"
        }
        val packageName = status.targetAppPackageName ?: "未知包名"
        val version = status.targetAppVersion?.takeIf { it.isNotBlank() } ?: "版本未知"
        val base = "$packageName · $version"
        if (!isTargetMismatch(status)) {
            return base
        }
        val active = status.targetAppActivePackageName ?: "未知"
        return "$base\n当前控制目标：$active（重启电视端应用后生效）"
    }

    private fun isTargetMismatch(status: RuntimeStatus): Boolean {
        val detected = status.targetAppPackageName ?: return false
        val active = status.targetAppActivePackageName ?: return false
        return detected != active
    }

    private fun ipLevel(status: RuntimeStatus): StatusLevel =
        if (status.tvIp.isNullOrBlank()) StatusLevel.WARN else StatusLevel.OK

    private fun llmLevel(status: RuntimeStatus): StatusLevel =
        if (status.llmConfigured) StatusLevel.OK else StatusLevel.ERROR

    private fun llmValue(status: RuntimeStatus): String {
        if (!status.llmConfigured) {
            return "未配置，请在手机网页填写 base_url、api_key 和 model"
        }
        val masked = status.llmMaskedApiKey ?: "API Key 已保存"
        return "已配置 · $masked"
    }

    private fun taskValue(status: RuntimeStatus): String {
        val detail = status.taskDetail?.takeIf { it.isNotBlank() }
        return if (detail == null) status.taskState else "${status.taskState} · $detail"
    }
}
