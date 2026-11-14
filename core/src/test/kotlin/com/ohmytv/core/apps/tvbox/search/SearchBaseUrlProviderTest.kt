package com.ohmytv.core.apps.tvbox.search

import kotlin.test.Test
import kotlin.test.assertEquals

class SearchBaseUrlProviderTest {
    @Test
    fun `优先回环地址再使用局域网地址`() {
        val provider = DefaultSearchBaseUrlProvider(9978) { "10.0.0.8" }

        assertEquals(
            listOf("http://127.0.0.1:9978", "http://10.0.0.8:9978"),
            provider.baseUrls(),
        )
    }

    @Test
    fun `没有局域网地址时只使用回环地址`() {
        assertEquals(
            listOf("http://127.0.0.1:9978"),
            DefaultSearchBaseUrlProvider(searchPort = 9978) { null }.baseUrls(),
        )
    }

    @Test
    fun `局域网地址与回环地址相同时避免重复`() {
        assertEquals(
            listOf("http://127.0.0.1:9978"),
            DefaultSearchBaseUrlProvider(searchPort = 9978) { "127.0.0.1" }.baseUrls(),
        )
    }

    @Test
    fun `插件未声明搜索端口时返回空列表`() {
        assertEquals(emptyList(), DefaultSearchBaseUrlProvider(searchPort = null) { "10.0.0.8" }.baseUrls())
    }

    @Test
    fun `非法端口被拒绝`() {
        kotlin.test.assertFailsWith<IllegalArgumentException> {
            DefaultSearchBaseUrlProvider(searchPort = 0) { null }
        }
    }
}
