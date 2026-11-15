package com.ohmytv.core.pairing

/**
 * 去掉配对地址里的一次性 `pair` 查询参数。
 *
 * 扫码得到的地址形如 `http://<tv>:8080/?pair=<token>`，令牌只能兑换一次。
 * 手机壳要把地址存下来供下次启动复用，但必须剥掉令牌，否则重启后带着失效
 * 令牌请求首页会被服务端拒绝，用户被退回扫码页。只保留协议、主机、端口、
 * 路径与其余查询参数。
 */
fun stripPairToken(url: String): String {
    val queryStart = url.indexOf('?')
    if (queryStart < 0) {
        return url
    }
    val fragmentStart = url.indexOf('#')
    val queryEnd = if (fragmentStart > queryStart) fragmentStart else url.length
    val query = url.substring(queryStart + 1, queryEnd)
    val fragment = if (fragmentStart >= 0) url.substring(fragmentStart) else ""
    val kept = query.split('&')
        .filter { it.isNotBlank() }
        .filterNot { it.substringBefore('=').equals("pair", ignoreCase = true) }
    val base = url.substring(0, queryStart)
    return when {
        kept.isEmpty() -> base + fragment
        else -> base + "?" + kept.joinToString("&") + fragment
    }
}
