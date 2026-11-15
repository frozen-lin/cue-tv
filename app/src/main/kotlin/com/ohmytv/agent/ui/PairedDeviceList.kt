package com.ohmytv.agent.ui

import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.pairing.PairedDevice
import com.ohmytv.server.AutoEvictionNotice
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 主页「已配对设备」的一行：只带展示所需的字段。 */
data class PairedDeviceRow(
    val deviceId: String,
    val displayName: String,
    val pairedAtText: String,
)

/**
 * 主页「已配对设备」区域的渲染数据。
 *
 * 排序与文案都在 [buildPairedDeviceList] 里定好，Activity 只负责把字段塞进控件。
 */
data class PairedDeviceListState(
    val rows: List<PairedDeviceRow>,
    val autoEvictionDeviceName: String?,
) {
    val isEmpty: Boolean get() = rows.isEmpty()
}

private val PAIRED_AT_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

/**
 * 把设备状态流换算成可直接渲染的列表。
 *
 * 排序用最近连接序号而不是时间戳：电视长期断电或用户改时间时，
 * 时间戳会失真，序号不会。设备名在这里统一过脱敏器，控件层不再接触原文。
 *
 * 行里显示的是配对时间而不是「最近连接时间」：`PairedDevice` 只保存配对时间戳，
 * 最近连接只有单调序号（ADR-0011 用它做淘汰排序），所以文案明确写「配对时间」，
 * 「最近连接」的信息由排序体现。
 */
fun buildPairedDeviceList(
    devices: List<PairedDevice>,
    autoEvictionNotice: AutoEvictionNotice?,
    zone: ZoneId = ZoneId.systemDefault(),
): PairedDeviceListState = PairedDeviceListState(
    rows = devices
        .sortedByDescending { it.lastConnectedSeq }
        .map { device ->
            PairedDeviceRow(
                deviceId = device.id,
                displayName = SensitiveTextRedactor.redact(device.name).orEmpty(),
                pairedAtText = formatPairedAt(device.pairedAtMillis, zone),
            )
        },
    autoEvictionDeviceName = autoEvictionNotice?.deviceName,
)

private fun formatPairedAt(millis: Long, zone: ZoneId): String =
    PAIRED_AT_FORMATTER.format(Instant.ofEpochMilli(millis).atZone(zone))
