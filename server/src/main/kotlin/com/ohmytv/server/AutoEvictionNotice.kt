package com.ohmytv.server

/**
 * 最近一次自动淘汰记录，只供电视主页展示。
 *
 * 满额配对会挤掉最久未连接的一台设备，电视上要让主人看到这件事；
 * 记录不弹窗、不需要交互，被下一条淘汰覆盖，也不落盘（电视重启后清空）。
 * [deviceName] 在生成时已经过脱敏器。
 */
data class AutoEvictionNotice(
    val deviceName: String,
    val evictedAtMillis: Long,
)
