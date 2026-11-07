package com.onmytv.server

/**
 * 网页资源通过 classloader 读取，保证打进 APK 后仍可访问。
 */
internal object WebAssets {
    val indexHtml: String by lazy {
        val stream = WebAssets::class.java.classLoader
            .getResourceAsStream("web/index.html")
            ?: error("缺少网页资源 web/index.html")
        stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
