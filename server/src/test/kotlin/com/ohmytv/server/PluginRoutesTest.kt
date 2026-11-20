package com.ohmytv.server

import com.ohmytv.core.apps.ActiveAppPlugin
import com.ohmytv.core.apps.DefaultAppStore
import com.ohmytv.core.apps.mgtv.MgtvPlugin
import com.ohmytv.core.apps.tvbox.TvBoxPlugin
import com.ohmytv.server.support.routeJson
import com.ohmytv.testkit.FakeClock
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PluginRoutesTest {

    @Test
    fun `激活插件时下发显示名图标与能力清单`() = testApplication {
        val controller = startAgent()
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = pairingClient().get("/api/plugin") {
            header(HttpHeaders.Cookie, "tv_session=$cookie")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        val body = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        assertEquals("true", body["active"]?.jsonPrimitive?.content)
        val plugin = requireNotNull(body["plugin"]).jsonObject
        assertEquals("tvbox", plugin["id"]?.jsonPrimitive?.content)
        assertEquals("影视仓", plugin["displayName"]?.jsonPrimitive?.content)
        assertEquals("tv", plugin["icon"]?.jsonPrimitive?.content)
        assertEquals(
            listOf("search", "playback", "switchSource", "launchApp"),
            plugin["capabilities"]?.jsonArray?.map { it.jsonPrimitive.content },
        )
    }

    @Test
    fun `未激活插件时返回空插件块`() = testApplication {
        val controller = TvAgentController(clock = FakeClock(), config = TvAgentConfig())
        application { installTvAgent(controller = controller) }
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = pairingClient().get("/api/plugin") {
            header(HttpHeaders.Cookie, "tv_session=$cookie")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        val body = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        assertEquals("false", body["active"]?.jsonPrimitive?.content)
        assertTrue(body["plugin"] is JsonNull)
    }

    @Test
    fun `未认证访问插件接口返回 401`() = testApplication {
        startAgent()

        assertEquals(HttpStatusCode.Unauthorized, pairingClient().get("/api/plugin").status)
    }

    @Test
    fun `状态接口下发已安装列表与默认应用且不暴露包名端口`() = testApplication {
        val controller = pluginController(DefaultAppStore.InMemory())
        application { installTvAgent(controller = controller) }
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = pairingClient().get("/api/plugin") {
            header(HttpHeaders.Cookie, "tv_session=$cookie")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        val body = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        assertEquals(
            listOf("tvbox", "mgtv"),
            body["installedPlugins"]?.jsonArray?.map {
                it.jsonObject["id"]?.jsonPrimitive?.content
            },
        )
        assertEquals("tvbox", body["defaultAppId"]?.jsonPrimitive?.content)
        assertTrue(body["defaultAppWarning"] is JsonNull)
        val text = response.bodyAsText()
        assertFalse(text.contains("9978"))
        assertFalse(text.contains("com.huawei.himovceie"))
        assertFalse(text.contains("com.hunantv.license"))
    }

    @Test
    fun `保存默认应用后读接口与存储保持一致`() = testApplication {
        val store = DefaultAppStore.InMemory()
        val controller = pluginController(store)
        application { installTvAgent(controller = controller) }
        val cookie = pairingClient().pairAndGetCookie(controller)

        val saved = pairingClient().put("/api/plugin/default-app") {
            header(HttpHeaders.Cookie, "tv_session=$cookie")
            contentType(ContentType.Application.Json)
            setBody("""{"pluginId":"mgtv"}""")
        }

        assertEquals(HttpStatusCode.OK, saved.status)
        val savedBody = Json.parseToJsonElement(saved.bodyAsText()).jsonObject
        assertEquals("mgtv", savedBody["defaultAppId"]?.jsonPrimitive?.content)
        assertEquals("mgtv", store.load())

        val reread = pairingClient().get("/api/plugin") {
            header(HttpHeaders.Cookie, "tv_session=$cookie")
        }
        assertEquals(
            "mgtv",
            Json.parseToJsonElement(reread.bodyAsText()).jsonObject["defaultAppId"]?.jsonPrimitive?.content,
        )
    }

    @Test
    fun `未认证保存默认应用返回 401`() = testApplication {
        application { installTvAgent(controller = TvAgentController(clock = FakeClock())) }

        val response = pairingClient().put("/api/plugin/default-app") {
            contentType(ContentType.Application.Json)
            setBody("""{"pluginId":"mgtv"}""")
        }

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `默认应用卸载后保留选择值并给出警告`() = testApplication {
        val store = DefaultAppStore.InMemory().apply { save("qigua") }
        val controller = pluginController(store)
        application { installTvAgent(controller = controller) }
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = pairingClient().get("/api/plugin") {
            header(HttpHeaders.Cookie, "tv_session=$cookie")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        val body = Json.parseToJsonElement(response.bodyAsText()).jsonObject
        assertEquals("qigua", body["defaultAppId"]?.jsonPrimitive?.content)
        assertTrue(
            body["defaultAppWarning"]?.jsonPrimitive?.content?.contains("未安装") == true,
        )
        assertEquals("tvbox", body["plugin"]?.jsonObject?.get("id")?.jsonPrimitive?.content)
    }

    @Test
    fun `保存未安装的应用返回 400`() = testApplication {
        val store = DefaultAppStore.InMemory()
        val controller = pluginController(store)
        application { installTvAgent(controller = controller) }
        val cookie = pairingClient().pairAndGetCookie(controller)

        val response = pairingClient().put("/api/plugin/default-app") {
            header(HttpHeaders.Cookie, "tv_session=$cookie")
            contentType(ContentType.Application.Json)
            setBody("""{"pluginId":"qigua"}""")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertNull(store.load())
    }
}

private fun pluginController(store: DefaultAppStore): TvAgentController {
    val installed = listOf(
        ActiveAppPlugin(TvBoxPlugin(), "com.huawei.himovceie", "5.0"),
        ActiveAppPlugin(MgtvPlugin(), "com.hunantv.license", "9.0"),
    )
    return TvAgentController(
        clock = FakeClock(),
        config = TvAgentConfig(),
        defaultAppStore = store,
        activeAppPlugin = installed.first().plugin,
        activeAppPlugins = installed,
    )
}
