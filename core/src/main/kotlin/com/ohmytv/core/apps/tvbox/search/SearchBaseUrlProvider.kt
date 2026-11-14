package com.ohmytv.core.apps.tvbox.search

/** 提供候选远程搜索地址，按优先级排序。 */
interface SearchBaseUrlProvider {
    fun baseUrls(): List<String>
}

/**
 * 默认地址策略：优先本机回环地址，再尝试局域网地址。
 * 电视上的影视仓服务监听所有网卡，回环成功时无需经过 Wi-Fi。
 * 插件未声明搜索端口时返回空列表，由搜索网关直接回退界面搜索。
 */
class DefaultSearchBaseUrlProvider(
    private val searchPort: Int?,
    private val lanIpv4Provider: () -> String?,
) : SearchBaseUrlProvider {
    init {
        require(searchPort == null || searchPort in 1..65535) { "搜索端口必须在 1..65535 之间或留空" }
    }

    override fun baseUrls(): List<String> {
        val port = searchPort ?: return emptyList()
        val loopback = "http://127.0.0.1:$port"
        val lanIp = lanIpv4Provider()?.trim().orEmpty()
        if (lanIp.isEmpty() || lanIp == "127.0.0.1") {
            return listOf(loopback)
        }
        return listOf(loopback, "http://$lanIp:$port")
    }
}
