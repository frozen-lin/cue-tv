package com.ohmytv.core.vision

import com.ohmytv.core.device.Screenshot

/** 视觉模型对当前界面的描述；只提供信息，不直接操作设备。 */
data class VisionDescription(
    val available: Boolean,
    val description: String? = null,
    val suggestions: List<String> = emptyList(),
    val error: String? = null,
)

/**
 * 视觉模型抽象。
 *
 * 实现只能返回界面描述和建议，不能点击、输入或启动应用；
 * 未配置时返回结构化错误，调用方不得阻塞 Agent 主流程。
 */
interface VisionClient {
    suspend fun describe(screenshot: Screenshot, reason: String): VisionDescription
}

/** 未配置视觉模型时使用的实现。 */
object UnconfiguredVisionClient : VisionClient {
    const val MESSAGE: String = "视觉模型未配置"

    override suspend fun describe(screenshot: Screenshot, reason: String): VisionDescription =
        VisionDescription(available = false, error = MESSAGE)
}
