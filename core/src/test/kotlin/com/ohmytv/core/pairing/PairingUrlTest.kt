package com.ohmytv.core.pairing

import kotlin.test.Test
import kotlin.test.assertEquals

class PairingUrlTest {

    @Test
    fun `去掉一次性 pair 参数并保留主机`() {
        assertEquals(
            "http://192.168.1.5:8080/",
            stripPairToken("http://192.168.1.5:8080/?pair=abc123"),
        )
    }

    @Test
    fun `保留其余查询参数`() {
        assertEquals(
            "http://192.168.1.5:8080/?foo=1",
            stripPairToken("http://192.168.1.5:8080/?pair=abc&foo=1"),
        )
    }

    @Test
    fun `pair 参数名大小写不敏感`() {
        assertEquals(
            "http://192.168.1.5:8080/",
            stripPairToken("http://192.168.1.5:8080/?Pair=abc"),
        )
    }

    @Test
    fun `无 pair 参数时原样返回`() {
        assertEquals(
            "http://192.168.1.5:8080/",
            stripPairToken("http://192.168.1.5:8080/"),
        )
        assertEquals(
            "http://192.168.1.5:8080/?foo=1",
            stripPairToken("http://192.168.1.5:8080/?foo=1"),
        )
    }

    @Test
    fun `保留路径与片段`() {
        assertEquals(
            "http://192.168.1.5:8080/app?foo=1#/",
            stripPairToken("http://192.168.1.5:8080/app?pair=abc&foo=1#/"),
        )
    }

    @Test
    fun `缺少等号的 pair 也去掉`() {
        assertEquals(
            "http://192.168.1.5:8080/",
            stripPairToken("http://192.168.1.5:8080/?pair"),
        )
    }
}
