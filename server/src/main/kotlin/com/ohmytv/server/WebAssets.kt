package com.ohmytv.server

/**
 * 网页资源通过 classloader 读取，保证打进 APK 后仍可访问。
 */
internal object WebAssets {
    val indexHtml: String by lazy { readResource("web/index.html") }

    val appCss: String by lazy { readResource("web/app.css") }

    val appJs: String by lazy { readResource("web/app.js") }

    private fun readResource(name: String): String {
        val stream = WebAssets::class.java.classLoader.getResourceAsStream(name)
            ?: error("缺少网页资源 $name")
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
