package com.ohmytv.server.support

/**
 * 网页资源通过 classloader 读取，保证打进 APK 后仍可访问。
 * 首页与 assets 目录都由 Vite 构建生成，源码位于仓库根目录的 web/。
 */
internal object WebAssets {
    private val classLoader = WebAssets::class.java.classLoader

    val indexHtml: String by lazy { readText("web/index.html") }

    /**
     * 读取 Vite 生成的 assets 文件。
     * 路径为空、含空段或包含 .. 时返回 null，避免越出 assets 目录。
     */
    fun asset(path: String): ByteArray? {
        val normalized = path.trim().trimStart('/')
        if (normalized.isEmpty()) {
            return null
        }
        if (normalized.split('/').any { it.isEmpty() || it == "." || it == ".." }) {
            return null
        }
        return classLoader.getResourceAsStream("web/assets/$normalized")?.use { it.readBytes() }
    }

    private fun readText(name: String): String {
        val stream = classLoader.getResourceAsStream(name)
            ?: error("缺少网页资源 $name，请先运行 npm run build")
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
