package com.ohmytv.core.apps.tvbox.search

import com.ohmytv.core.search.SearchErrorCode
import com.ohmytv.core.search.SearchSource
import com.ohmytv.core.search.SearchTransport
import com.ohmytv.core.search.SearchTransportError
import com.ohmytv.core.search.SearchTransportException
import com.ohmytv.core.search.TransportResponse

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteThenUiSearchGatewayTest {
    private val config = SearchPollConfig(
        uiTimeoutMs = 8_000L,
        pollIntervalMs = 300L,
        emptyStableMs = 1_500L,
    )

    @Test
    fun `远程搜索成功后返回结果且不回退`() = runTest {
        val transport = FakeSearchTransport { _, _ -> TransportResponse(200, "ok") }
        val device = SequencedObservationGateway(listOf(realTvboxObservation()))
        val fallback = FakeUiSearchExecutor(UiSearchAttempt.Empty())
        val gateway = gateway(transport, device, fallback)

        val outcome = gateway.search("庆余年")

        assertTrue(outcome.success)
        assertEquals(SearchSource.REMOTE, outcome.source)
        assertFalse(outcome.fallbackUsed)
        assertEquals(12, outcome.resultCount)
        assertEquals(32, outcome.totalSources)
        assertEquals(2, outcome.cards.size)
        assertEquals(1, transport.calls.size)
        assertEquals(0, fallback.calls)
        assertEquals(mapOf("do" to "search", "word" to "庆余年"), transport.calls.single().second)
    }

    @Test
    fun `远程空结果时回退界面搜索一次`() = runTest {
        val transport = FakeSearchTransport { _, _ -> TransportResponse(200, "ok") }
        val device = SequencedObservationGateway(
            listOf(realTvboxObservation(summary = "搜索(0/32)", cards = emptyList())),
        )
        val fallback = FakeUiSearchExecutor(
            UiSearchAttempt.Completed(SearchResultParser.parse(realTvboxObservation())),
        )
        val gateway = gateway(transport, device, fallback)

        val outcome = gateway.search("庆余年")

        assertTrue(outcome.success)
        assertTrue(outcome.fallbackUsed)
        assertEquals(SearchSource.UI, outcome.source)
        assertEquals(12, outcome.resultCount)
        assertEquals(2, outcome.cards.size)
        assertEquals(listOf("庆余年"), fallback.keywords)
        assertEquals(1, transport.calls.size)
    }

    @Test
    fun `读超时后回退且不重复 POST`() = runTest {
        val transport = FakeSearchTransport { _, _ ->
            throw SearchTransportException(SearchTransportError.TIMEOUT, "读取超时")
        }
        val fallback = FakeUiSearchExecutor(
            UiSearchAttempt.Completed(SearchResultParser.parse(realTvboxObservation())),
        )
        val gateway = gateway(
            transport = transport,
            device = SequencedObservationGateway(listOf(emptyObservation())),
            fallback = fallback,
        )

        val outcome = gateway.search("庆余年")

        assertTrue(outcome.success)
        assertTrue(outcome.fallbackUsed)
        assertEquals(SearchSource.UI, outcome.source)
        assertEquals(1, transport.calls.size)
        assertEquals(1, fallback.calls)
    }

    @Test
    fun `回环地址连接拒绝时切换局域网地址`() = runTest {
        val transport = FakeSearchTransport { url, _ ->
            if (url.contains("127.0.0.1")) {
                throw SearchTransportException(SearchTransportError.CONNECTION_REFUSED)
            }
            TransportResponse(200, "ok")
        }
        val device = SequencedObservationGateway(listOf(realTvboxObservation()))
        val gateway = gateway(transport, device, FakeUiSearchExecutor(UiSearchAttempt.Empty()))

        val outcome = gateway.search("庆余年")

        assertTrue(outcome.success)
        assertEquals(SearchSource.REMOTE, outcome.source)
        assertEquals(2, transport.calls.size)
        assertEquals("http://127.0.0.1:9978/action", transport.calls[0].first)
        assertEquals("http://10.0.0.8:9978/action", transport.calls[1].first)
    }

    @Test
    fun `两个地址都连接拒绝时结构化回退`() = runTest {
        val transport = FakeSearchTransport { _, _ ->
            throw SearchTransportException(SearchTransportError.CONNECTION_REFUSED)
        }
        val fallback = FakeUiSearchExecutor(UiSearchAttempt.Failed(
            errorCode = SearchErrorCode.UI_FALLBACK_FAILED,
            message = "找不到搜索输入框",
        ))
        val gateway = gateway(
            transport = transport,
            device = SequencedObservationGateway(listOf(emptyObservation())),
            fallback = fallback,
        )

        val outcome = gateway.search("庆余年")

        assertFalse(outcome.success)
        assertTrue(outcome.fallbackUsed)
        assertEquals(SearchErrorCode.UI_FALLBACK_FAILED, outcome.errorCode)
        assertEquals(2, transport.calls.size)
        assertEquals(1, fallback.calls)
    }

    @Test
    fun `非 ok 响应触发回退`() = runTest {
        val transport = FakeSearchTransport { _, _ -> TransportResponse(200, "error") }
        val fallback = FakeUiSearchExecutor(
            UiSearchAttempt.Completed(SearchResultParser.parse(realTvboxObservation())),
        )
        val gateway = gateway(
            transport = transport,
            device = SequencedObservationGateway(listOf(emptyObservation())),
            fallback = fallback,
        )

        val outcome = gateway.search("庆余年")

        assertTrue(outcome.success)
        assertTrue(outcome.fallbackUsed)
        assertEquals(SearchSource.UI, outcome.source)
        assertEquals(1, transport.calls.size)
        assertEquals(1, fallback.calls)
    }

    @Test
    fun `结果数量大于零但卡片为空时不回退`() = runTest {
        val transport = FakeSearchTransport { _, _ -> TransportResponse(200, "ok") }
        val countOnly = realTvboxObservation(summary = "搜索(1/32)", cards = emptyList())
        val fallback = FakeUiSearchExecutor(
            UiSearchAttempt.Completed(SearchResultParser.parse(realTvboxObservation())),
        )
        val gateway = gateway(
            transport = transport,
            device = SequencedObservationGateway(listOf(countOnly)),
            fallback = fallback,
        )

        val outcome = gateway.search("庆余年")

        assertTrue(outcome.success)
        assertFalse(outcome.fallbackUsed)
        assertEquals(SearchSource.REMOTE, outcome.source)
        assertEquals(1, outcome.resultCount)
        assertTrue(outcome.cards.isEmpty())
        assertEquals(0, fallback.calls)
    }

    @Test
    fun `没有控制通道时返回结构化错误`() = runTest {
        val transport = FakeSearchTransport { _, _ -> TransportResponse(200, "ok") }
        val gateway = RemoteThenUiSearchGateway(
            transport = transport,
            baseUrlProvider = DefaultSearchBaseUrlProvider(9978) { null },
            deviceGateway = null,
            uiSearch = null,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val outcome = gateway.search("庆余年")

        assertFalse(outcome.success)
        assertFalse(outcome.fallbackUsed)
        assertEquals(SearchErrorCode.DEVICE_UNAVAILABLE, outcome.errorCode)
        assertTrue(outcome.suggestion.orEmpty().isNotEmpty())
    }

    @Test
    fun `界面搜索为空时返回未找到结果`() = runTest {
        val transport = FakeSearchTransport { _, _ -> TransportResponse(200, "ok") }
        val device = SequencedObservationGateway(
            listOf(realTvboxObservation(summary = "搜索(0/32)", cards = emptyList())),
        )
        val fallback = FakeUiSearchExecutor(UiSearchAttempt.Empty())
        val gateway = gateway(transport, device, fallback)

        val outcome = gateway.search("庆余年")

        assertFalse(outcome.success)
        assertTrue(outcome.fallbackUsed)
        assertEquals(SearchErrorCode.EMPTY_RESULT, outcome.errorCode)
        assertEquals(1, fallback.calls)
    }

    @Test
    fun `空白关键词直接返回错误且不发请求`() = runTest {
        val transport = FakeSearchTransport { _, _ -> TransportResponse(200, "ok") }
        val gateway = gateway(
            transport = transport,
            device = SequencedObservationGateway(listOf(emptyObservation())),
            fallback = FakeUiSearchExecutor(UiSearchAttempt.Empty()),
        )

        val outcome = gateway.search("   ")

        assertFalse(outcome.success)
        assertEquals(SearchErrorCode.INVALID_KEYWORD, outcome.errorCode)
        assertTrue(transport.calls.isEmpty())
        assertNull(outcome.resultCount)
    }

    @Test
    fun `远程请求成功后界面未出现结果页时回退一次`() = runTest {
        val transport = FakeSearchTransport { _, _ -> TransportResponse(200, "ok") }
        val device = SequencedObservationGateway(listOf(realSearchObservation()))
        val fallback = FakeUiSearchExecutor(
            UiSearchAttempt.Completed(SearchResultParser.parse(realTvboxObservation())),
        )
        val gateway = gateway(transport, device, fallback)

        val outcome = gateway.search("庆余年")

        assertTrue(outcome.success)
        assertTrue(outcome.fallbackUsed)
        assertEquals(1, fallback.calls)
    }

    @Test
    fun `超长关键词直接返回错误`() = runTest {
        val transport = FakeSearchTransport { _, _ -> TransportResponse(200, "ok") }
        val gateway = gateway(
            transport = transport,
            device = SequencedObservationGateway(listOf(emptyObservation())),
            fallback = FakeUiSearchExecutor(UiSearchAttempt.Empty()),
        )

        val outcome = gateway.search("a".repeat(101))

        assertFalse(outcome.success)
        assertEquals(SearchErrorCode.INVALID_KEYWORD, outcome.errorCode)
        assertTrue(transport.calls.isEmpty())
    }

    @Test
    fun `控制字符关键词直接返回错误`() = runTest {
        val transport = FakeSearchTransport { _, _ -> TransportResponse(200, "ok") }
        val gateway = gateway(
            transport = transport,
            device = SequencedObservationGateway(listOf(emptyObservation())),
            fallback = FakeUiSearchExecutor(UiSearchAttempt.Empty()),
        )

        val outcome = gateway.search("庆\u0007余年")

        assertFalse(outcome.success)
        assertEquals(SearchErrorCode.INVALID_KEYWORD, outcome.errorCode)
        assertTrue(transport.calls.isEmpty())
    }

    @Test
    fun `没有候选地址时直接走回退`() = runTest {
        val transport = FakeSearchTransport { _, _ -> TransportResponse(200, "ok") }
        val gateway = RemoteThenUiSearchGateway(
            transport = transport,
            baseUrlProvider = object : SearchBaseUrlProvider {
                override fun baseUrls(): List<String> = emptyList()
            },
            deviceGateway = null,
            uiSearch = null,
            poller = UiSearchPoller(config) { testScheduler.currentTime },
        )

        val outcome = gateway.search("庆余年")

        assertFalse(outcome.success)
        assertEquals(SearchErrorCode.DEVICE_UNAVAILABLE, outcome.errorCode)
        assertTrue(transport.calls.isEmpty())
    }

    @Test
    fun `网络错误回退界面搜索`() = runTest {
        val transport = FakeSearchTransport { _, _ ->
            throw SearchTransportException(SearchTransportError.NETWORK, "网络错误")
        }
        val fallback = FakeUiSearchExecutor(
            UiSearchAttempt.Completed(SearchResultParser.parse(realTvboxObservation())),
        )
        val gateway = gateway(
            transport = transport,
            device = SequencedObservationGateway(listOf(emptyObservation())),
            fallback = fallback,
        )

        val outcome = gateway.search("庆余年")

        assertTrue(outcome.success)
        assertTrue(outcome.fallbackUsed)
        assertEquals(1, fallback.calls)
    }

    @Test
    fun `非 2xx 响应回退界面搜索`() = runTest {
        val transport = FakeSearchTransport { _, _ -> TransportResponse(503, "busy") }
        val fallback = FakeUiSearchExecutor(
            UiSearchAttempt.Completed(SearchResultParser.parse(realTvboxObservation())),
        )
        val gateway = gateway(
            transport = transport,
            device = SequencedObservationGateway(listOf(emptyObservation())),
            fallback = fallback,
        )

        val outcome = gateway.search("庆余年")

        assertTrue(outcome.success)
        assertTrue(outcome.fallbackUsed)
        assertEquals(1, fallback.calls)
    }

    @Test
    fun `界面搜索抛异常时返回结构化错误`() = runTest {
        val transport = FakeSearchTransport { _, _ ->
            throw SearchTransportException(SearchTransportError.TIMEOUT)
        }
        val fallback = ThrowingUiSearchExecutor()
        val gateway = gateway(
            transport = transport,
            device = SequencedObservationGateway(listOf(emptyObservation())),
            fallback = fallback,
        )

        val outcome = gateway.search("庆余年")

        assertFalse(outcome.success)
        assertTrue(outcome.fallbackUsed)
        assertEquals(SearchErrorCode.UI_FALLBACK_FAILED, outcome.errorCode)
        assertEquals(1, fallback.calls)
    }

    @Test
    fun `未知传输异常回退界面搜索`() = runTest {
        val transport = FakeSearchTransport { _, _ -> throw RuntimeException("未知错误") }
        val fallback = FakeUiSearchExecutor(
            UiSearchAttempt.Completed(SearchResultParser.parse(realTvboxObservation())),
        )
        val gateway = gateway(
            transport = transport,
            device = SequencedObservationGateway(listOf(emptyObservation())),
            fallback = fallback,
        )

        val outcome = gateway.search("庆余年")

        assertTrue(outcome.success)
        assertTrue(outcome.fallbackUsed)
        assertEquals(1, fallback.calls)
    }

    private fun kotlinx.coroutines.test.TestScope.gateway(
        transport: SearchTransport,
        device: com.ohmytv.core.device.DeviceGateway?,
        fallback: UiSearchExecutor?,
    ): RemoteThenUiSearchGateway = RemoteThenUiSearchGateway(
        transport = transport,
        baseUrlProvider = DefaultSearchBaseUrlProvider(9978) { "10.0.0.8" },
        deviceGateway = device,
        uiSearch = fallback,
        poller = UiSearchPoller(config) { testScheduler.currentTime },
    )
}
