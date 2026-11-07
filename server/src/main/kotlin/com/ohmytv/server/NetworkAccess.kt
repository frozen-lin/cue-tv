package com.ohmytv.server

import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI

/**
 * 局域网访问与同源校验。
 *
 * 只接受 10/8、172.16/12、192.168/16、127.0.0.0/8 以及 IPv6 回环。
 * 主机名只放行 localhost，避免对不可信输入做 DNS 查询。
 */
object NetworkAccess {
    private val ipv4Pattern = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")
    private val ipv6Pattern = Regex("""^[0-9a-fA-F:.]+$""")

    fun isPrivateOrLoopback(rawHost: String): Boolean {
        val host = normalizeHost(rawHost)
        if (host.isEmpty()) {
            return false
        }
        if (host.equals("localhost", ignoreCase = true)) {
            return true
        }
        val address = parseLiteral(host) ?: return false
        if (address.isLoopbackAddress) {
            return true
        }
        return address is Inet4Address && address.isSiteLocalAddress
    }

    /**
     * 校验 WebSocket Origin。
     *
     * 不信任请求的 Host 头（可被 DNS 重绑定伪造）。Origin 的 host 必须是
     * 私有网段/回环 IP 字面量或 localhost，端口必须等于服务实际端口。
     */
    fun isSameOrigin(origin: String, expectedPort: Int): Boolean {
        val originUri = runCatching { URI(origin.trim()) }.getOrNull() ?: return false
        val scheme = originUri.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") {
            return false
        }
        val originHost = originUri.host ?: return false
        if (!isPrivateOrLoopback(originHost)) {
            return false
        }
        val originPort = when {
            originUri.port != -1 -> originUri.port
            scheme == "https" -> 443
            else -> 80
        }
        return originPort == expectedPort
    }

    private fun normalizeHost(rawHost: String): String {
        var host = rawHost.trim()
        if (host.startsWith("[")) {
            host = host.substringAfter('[').substringBefore(']')
        }
        return host.substringBefore('%')
    }

    private fun parseLiteral(host: String): InetAddress? {
        val isIpv4 = ipv4Pattern.matches(host)
        val isIpv6 = host.contains(':') && ipv6Pattern.matches(host)
        if (!isIpv4 && !isIpv6) {
            return null
        }
        return runCatching { InetAddress.getByName(host) }.getOrNull()
    }
}
