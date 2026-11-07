package com.onmytv.testkit

import com.onmytv.core.device.ActionResult
import com.onmytv.core.device.MediaState
import com.onmytv.core.device.Observation
import com.onmytv.core.device.Screenshot

/**
 * 设备脚本：按类别预设脚本化网关每次调用应返回的结果。
 *
 * 观测、截图、媒体状态和动作结果四类各自维护独立游标，按列表顺序消费。
 * 某一类列表耗尽后重复返回最后一个元素，而不是返回空观测：
 * 这样测试可以显式构造“画面不再变化”的稳定状态，而不用预估调用次数。
 * 某一类列表为空时返回该类默认值：空观测、黑屏截图、未知媒体状态、成功。
 *
 * 构造时对传入列表做防御性拷贝，调用方之后修改原列表不会影响脚本。
 */
class DeviceScript(
    observations: List<Observation> = emptyList(),
    screenshots: List<Screenshot> = emptyList(),
    mediaStates: List<MediaState> = emptyList(),
    actionResults: List<ActionResult> = emptyList(),
) {
    val observations: List<Observation> = observations.toList()
    val screenshots: List<Screenshot> = screenshots.toList()
    val mediaStates: List<MediaState> = mediaStates.toList()
    val actionResults: List<ActionResult> = actionResults.toList()
}
