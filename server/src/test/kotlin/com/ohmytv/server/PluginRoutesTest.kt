package com.ohmytv.server

import com.ohmytv.testkit.FakeClock
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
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
}
