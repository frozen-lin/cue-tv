package com.ohmytv.core.net

import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * 使用 NetworkInterface 获取局域网 IPv4 地址，避免已废弃的 WifiManager API。
 */
object NetworkAddress {
    private val virtualInterfacePrefixes = listOf("tun", "tap", "rmnet", "dummy", "ppp")

    fun findLanIpv4(): String? {
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull()
            ?: return null

        var fallback: String? = null
        for (networkInterface in interfaces) {
            val name = runCatching { networkInterface.name }.getOrNull()?.lowercase() ?: continue
            if (virtualInterfacePrefixes.any { name.startsWith(it) }) {
                continue
            }
            val isUp = runCatching { networkInterface.isUp }.getOrDefault(false)
            val isLoopback = runCatching { networkInterface.isLoopback }.getOrDefault(true)
            if (!isUp || isLoopback) {
                continue
            }

            val addresses = runCatching { networkInterface.inetAddresses }.getOrNull() ?: continue
            for (address in addresses) {
                if (address !is Inet4Address || address.isLoopbackAddress) {
                    continue
                }
                // 服务器只接受私有网段来源，公网或 CGNAT 地址不作为二维码地址。
                if (!address.isSiteLocalAddress) {
                    continue
                }
                val host = address.hostAddress ?: continue
                if (name.contains("wlan") || name.contains("wifi") || name.contains("eth")) {
                    return host
                }
                if (fallback == null) {
                    fallback = host
                }
            }
        }
        return fallback
    }
}
