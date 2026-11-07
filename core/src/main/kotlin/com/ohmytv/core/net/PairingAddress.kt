package com.ohmytv.core.net

/** 二维码与访问地址的纯函数构造，便于 JVM 测试。 */
object PairingAddress {
    fun build(ip: String, port: Int, token: String): String {
        require(port in 1..65535) { "端口必须在 1..65535 之间" }
        require(ip.isNotBlank()) { "电视 IP 不能为空" }
        require(token.isNotBlank()) { "配对令牌不能为空" }
        return "http://$ip:$port/?pair=$token"
    }

    fun displayUrl(ip: String, port: Int): String {
        require(port in 1..65535) { "端口必须在 1..65535 之间" }
        require(ip.isNotBlank()) { "电视 IP 不能为空" }
        return "http://$ip:$port"
    }
}

/** 当前局域网 IPv4 提供者；Android 实现使用 NetworkInterface。 */
interface LanIpProvider {
    fun currentIpv4(): String?
}

/** 一次 IP 变化判定。 */
data class IpChange(
    val previous: String?,
    val current: String?,
) {
    val changed: Boolean get() = previous != current
}

/**
 * 记录上一次 IP 并判断是否需要刷新二维码。
 *
 * 网络断开时 current 为 null，同样视为变化，界面应显示“IP 未获取”。
 */
class IpChangeTracker {
    private var last: String? = null

    @Synchronized
    fun update(current: String?): IpChange {
        val change = IpChange(previous = last, current = current)
        last = current
        return change
    }
}
