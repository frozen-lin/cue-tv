package com.ohmytv.testkit

import com.ohmytv.core.device.Screenshot
import com.ohmytv.core.vision.VisionClient
import com.ohmytv.core.vision.VisionDescription

/** 记录调用并返回预设描述的假视觉客户端。 */
class FakeVisionClient(
    @Volatile var result: VisionDescription = VisionDescription(
        available = true,
        description = "界面上有搜索框和结果列表",
        suggestions = listOf("点击第一个结果"),
    ),
) : VisionClient {
    private val recorded = mutableListOf<String>()

    val reasons: List<String>
        get() = synchronized(recorded) { recorded.toList() }

    override suspend fun describe(screenshot: Screenshot, reason: String): VisionDescription {
        synchronized(recorded) { recorded += reason }
        return result
    }
}
