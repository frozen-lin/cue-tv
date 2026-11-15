package com.ohmytv.core.pairing

/**
 * 一台已配对设备。
 *
 * [credentialHash] 是长期凭据的 SHA-256 摘要，明文凭据只下发给手机、不留在服务端。
 * [lastConnectedSeq] 是淘汰排序键：由 [PairedDeviceRegistry] 单调分配，与真实时间无关，
 * 避免电视长期断电、跨时区或用户改时间导致淘汰顺序失真。
 * [pairedAtMillis] 只用于电视端展示，不参与任何判断。
 */
data class PairedDevice(
    val id: String,
    val name: String,
    val credentialHash: String,
    val lastConnectedSeq: Long,
    val pairedAtMillis: Long,
)
