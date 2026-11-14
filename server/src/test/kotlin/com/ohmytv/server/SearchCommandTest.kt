package com.ohmytv.server

import com.ohmytv.core.search.SearchCard
import com.ohmytv.core.search.SearchErrorCode
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.search.SearchOutcome
import com.ohmytv.core.search.SearchSource
import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.DeviceLimits
import com.ohmytv.protocol.ProtocolJson
import com.ohmytv.protocol.ServerMessage
import com.ohmytv.testkit.FakeClock
import com.ohmytv.testkit.FakeSearchGateway
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import io.ktor.websocket.close
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SearchCommandTest {

    @Test
    fun `搜索成功后先发 searching 状态再返回结果`() = testApplication {
        val fake = FakeSearchGateway()
        fake.enqueueSuccess(
            resultCount = 1,
            totalSources = 32,
            cards = listOf(SearchCard("庆余年", "玩偶哥哥┃4K弹幕", "全36集", "0.2.0")),
        )
        val controller = startAgent(searchGateway = fake)
        val ws = openSearchSession(controller)

        ws.sendClientMessage(ClientMessage.Search(" 庆余年 "))

        assertEquals(
            ServerMessage.State(state = "searching", detail = "庆余年"),
            ws.receiveMessage(),
        )
        val result = assertIs<ServerMessage.SearchResult>(ws.receiveMessage()).result
        assertTrue(result.success)
        assertEquals("庆余年", result.keyword)
        assertEquals(1, result.resultCount)
        assertEquals(32, result.totalSources)
        assertEquals(1, result.cards.size)
        assertEquals("庆余年", result.cards.single().title)
        assertEquals("玩偶哥哥┃4K弹幕", result.cards.single().source)
        assertEquals("remote", result.source)
        assertFalse(result.fallbackUsed)
        assertEquals(listOf("庆余年"), fake.searchedKeywords)
        ws.close()
    }

    @Test
    fun `空白超长和控制字符关键词被拒绝且不调用网关`() = testApplication {
        val fake = FakeSearchGateway()
        val controller = startAgent(searchGateway = fake)
        val ws = openSearchSession(controller)

        listOf(
            "",
            "   ",
            "a".repeat(DeviceLimits.MAX_SEARCH_KEYWORD_LENGTH + 1),
            "庆\u0007余年",
        ).forEach { keyword ->
            ws.sendClientMessage(ClientMessage.Search(keyword))
            assertIs<ServerMessage.Error>(ws.receiveMessage())
        }

        assertTrue(fake.searchedKeywords.isEmpty())
        ws.close()
    }

    @Test
    fun `每秒最多执行一次搜索`() = testApplication {
        val clock = FakeClock()
        val fake = FakeSearchGateway()
        fake.enqueueSuccess(resultCount = 1)
        fake.enqueueSuccess(resultCount = 2)
        val controller = startAgent(clock = clock, searchGateway = fake)
        val ws = openSearchSession(controller)

        ws.sendClientMessage(ClientMessage.Search("庆余年"))
        assertEquals(ServerMessage.State(state = "searching", detail = "庆余年"), ws.receiveMessage())
        assertIs<ServerMessage.SearchResult>(ws.receiveMessage())

        ws.sendClientMessage(ClientMessage.Search("庆余年"))
        val limited = assertIs<ServerMessage.SearchResult>(ws.receiveMessage()).result
        assertFalse(limited.success)
        assertEquals("RATE_LIMITED", limited.errorCode)

        clock.advanceBy(1_001L)
        ws.sendClientMessage(ClientMessage.Search("庆余年"))
        assertEquals(ServerMessage.State(state = "searching", detail = "庆余年"), ws.receiveMessage())
        val accepted = assertIs<ServerMessage.SearchResult>(ws.receiveMessage()).result
        assertTrue(accepted.success)
        assertEquals(2, accepted.resultCount)
        ws.close()
    }

    @Test
    fun `搜索结果中的地址与凭证被脱敏`() = testApplication {
        val fake = FakeSearchGateway()
        fake.enqueue(
            SearchOutcome(
                success = true,
                resultCount = 1,
                totalSources = 1,
                cards = listOf(
                    SearchCard(
                        title = "庆余年 https://example.test/a.m3u8?token=secret",
                        source = "播放地址：https://example.test/live?token=abc",
                        note = "token={{SECRET_sx9h0b1v}}",
                        nodeId = "0.2.0",
                    ),
                ),
                source = SearchSource.REMOTE,
            ),
        )
        val controller = startAgent(searchGateway = fake)
        val ws = openSearchSession(controller)

        ws.sendClientMessage(ClientMessage.Search("庆余年"))
        assertEquals(ServerMessage.State(state = "searching", detail = "庆余年"), ws.receiveMessage())
        val message = ws.receiveMessage()
        val result = assertIs<ServerMessage.SearchResult>(message).result
        val card = result.cards.single()

        assertFalse(card.title.contains("http"))
        assertFalse(card.title.contains("m3u8"))
        assertFalse(card.title.contains("token=secret"))
        assertFalse(card.source.orEmpty().contains("http"))
        assertFalse(card.note.orEmpty().contains("secret"))

        val json = ProtocolJson.encodeToString(ServerMessage.serializer(), message)
        assertFalse(json.contains("example.test"))
        assertFalse(json.contains("m3u8"))
        assertFalse(json.contains("token=secret"))
        assertFalse(json.contains("播放地址"))
        ws.close()
    }

    @Test
    fun `搜索网关异常时返回结构化错误`() = testApplication {
        val failing = object : SearchGateway {
            override suspend fun search(keyword: String): SearchOutcome {
                throw IllegalStateException("boom")
            }
        }
        val controller = startAgent(searchGateway = failing)
        val ws = openSearchSession(controller)

        ws.sendClientMessage(ClientMessage.Search("庆余年"))

        assertEquals(ServerMessage.State(state = "searching", detail = "庆余年"), ws.receiveMessage())
        val result = assertIs<ServerMessage.SearchResult>(ws.receiveMessage()).result
        assertFalse(result.success)
        assertEquals("INTERNAL_ERROR", result.errorCode)
        assertTrue(result.suggestion.orEmpty().isNotEmpty())
        assertTrue(result.suggestion.orEmpty().contains("影视仓"))
        ws.close()
    }

    @Test
    fun `搜索网关未初始化时返回结构化错误`() = testApplication {
        val controller = startAgent(searchGateway = null)
        val ws = openSearchSession(controller)

        ws.sendClientMessage(ClientMessage.Search("庆余年"))

        assertEquals(ServerMessage.State(state = "searching", detail = "庆余年"), ws.receiveMessage())
        val result = assertIs<ServerMessage.SearchResult>(ws.receiveMessage()).result
        assertFalse(result.success)
        assertEquals("UNAVAILABLE", result.errorCode)
        ws.close()
    }

    @Test
    fun `网页包含搜索输入框和结果区域`() = testApplication {
        startAgent()

        val page = pairingClient().get("/")

        assertEquals(HttpStatusCode.OK, page.status)
        val body = webBundle()
        assertTrue(body.contains("例如：搜索庆余年并播放第一集"))
        assertTrue(body.contains("搜索结果"))
        assertTrue(body.contains("maxlength"))
        assertTrue(body.contains("100"))
    }

    @Test
    fun `回退搜索结果保留 fallback 标记`() = testApplication {
        val fake = FakeSearchGateway()
        fake.enqueue(
            SearchOutcome(
                success = true,
                resultCount = 4,
                totalSources = 4,
                cards = listOf(SearchCard("庆余年", "热播", "全36集")),
                fallbackUsed = true,
                source = SearchSource.UI,
            ),
        )
        val controller = startAgent(searchGateway = fake)
        val ws = openSearchSession(controller)

        ws.sendClientMessage(ClientMessage.Search("庆余年"))
        ws.receiveMessage()
        val result = assertIs<ServerMessage.SearchResult>(ws.receiveMessage()).result

        assertTrue(result.success)
        assertTrue(result.fallbackUsed)
        assertEquals("ui", result.source)
        ws.close()
    }

    @Test
    fun `搜索失败返回错误码和建议`() = testApplication {
        val fake = FakeSearchGateway()
        fake.enqueueFailure(
            errorCode = SearchErrorCode.DEVICE_UNAVAILABLE,
            message = "没有可用的电视控制通道",
            suggestion = "请启用无障碍服务后重试。",
        )
        val controller = startAgent(searchGateway = fake)
        val ws = openSearchSession(controller)

        ws.sendClientMessage(ClientMessage.Search("庆余年"))
        ws.receiveMessage()
        val result = assertIs<ServerMessage.SearchResult>(ws.receiveMessage()).result

        assertFalse(result.success)
        assertEquals("DEVICE_UNAVAILABLE", result.errorCode)
        assertEquals("没有可用的电视控制通道", result.error)
        assertTrue(result.suggestion.orEmpty().isNotEmpty())
        ws.close()
    }

    private suspend fun io.ktor.server.testing.ApplicationTestBuilder.openSearchSession(
        controller: TvAgentController,
    ): io.ktor.client.plugins.websocket.DefaultClientWebSocketSession {
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())
        return ws
    }
}
