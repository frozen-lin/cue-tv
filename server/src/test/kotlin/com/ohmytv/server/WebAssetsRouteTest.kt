package com.ohmytv.server

import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 验证 Ktor 托管的是 Vite 构建产物，而不是旧的手写网页。
 */
class WebAssetsRouteTest {
    @Test
    fun `首页返回 Vite 入口并引用构建资源`() = testApplication {
        startAgent()

        val response = pairingClient().get("/")

        assertEquals(HttpStatusCode.OK, response.status)
        val html = response.bodyAsText()
        assertTrue(html.contains("<div id=\"app\">"), "首页应挂载 Vue 根节点")
        assertTrue(html.contains("/assets/"), "首页应引用 Vite 构建资源")
        assertTrue(html.contains("<title>Cue</title>"), "首页标题应显示 Cue")
        assertFalse(html.contains("/app.js"), "首页不应再引用旧脚本")
        assertFalse(html.contains("/app.css"), "首页不应再引用旧样式")
        assertCsp(response)
    }

    @Test
    fun `assets 路由按扩展名返回正确类型并带安全响应头`() = testApplication {
        startAgent()
        val client = pairingClient()
        val html = client.get("/").bodyAsText()
        val paths = assetPaths(html)
        assertTrue(paths.any { it.endsWith(".js") }, "入口页应引用打包后的脚本")
        assertTrue(paths.any { it.endsWith(".css") }, "入口页应引用打包后的样式")

        paths.forEach { path ->
            val response = client.get(path)
            assertEquals(HttpStatusCode.OK, response.status, "资源 $path 应可访问")
            val expected = when {
                path.endsWith(".js") -> ContentType.Text.JavaScript
                path.endsWith(".css") -> ContentType.Text.CSS
                else -> error("测试未覆盖的资源类型 $path")
            }
            assertEquals(expected, response.contentType()?.withoutParameters())
            assertEquals("nosniff", response.headers["X-Content-Type-Options"])
            assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
            assertCsp(response)
        }
    }

    @Test
    fun `旧的手写资源路由已删除`() = testApplication {
        startAgent()
        val client = pairingClient()

        assertEquals(HttpStatusCode.NotFound, client.get("/app.js").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/app.css").status)
    }

    @Test
    fun `不存在的构建资源返回 404`() = testApplication {
        startAgent()

        val response = pairingClient().get("/assets/not-found-123.js")

        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    private fun assertCsp(response: HttpResponse) {
        val csp = assertNotNull(response.headers["Content-Security-Policy"])
        assertTrue(csp.contains("font-src 'self'"), "CSP 必须允许同源字体")
        assertTrue(csp.contains("script-src 'self'"), "CSP 必须只允许同源脚本")
        assertTrue(csp.contains("style-src 'self'"), "CSP 必须只允许同源样式")
        assertFalse(csp.contains("unsafe-inline"), "不应放开内联脚本或样式")
    }

    private fun assetPaths(html: String): List<String> =
        Regex("""(?:src|href)="(/assets/[^"]+)"""")
            .findAll(html)
            .map { it.groupValues[1] }
            .toList()
}
