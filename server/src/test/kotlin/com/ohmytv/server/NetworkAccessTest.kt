package com.ohmytv.server
import com.ohmytv.server.support.NetworkAccess

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NetworkAccessTest {
    @Test
    fun `只接受私有网段与回环地址`() {
        assertTrue(NetworkAccess.isPrivateOrLoopback("10.0.0.8"))
        assertTrue(NetworkAccess.isPrivateOrLoopback("172.16.0.1"))
        assertTrue(NetworkAccess.isPrivateOrLoopback("172.31.255.254"))
        assertTrue(NetworkAccess.isPrivateOrLoopback("192.168.1.30"))
        assertTrue(NetworkAccess.isPrivateOrLoopback("127.0.0.1"))
        assertTrue(NetworkAccess.isPrivateOrLoopback("localhost"))
        assertTrue(NetworkAccess.isPrivateOrLoopback("::1"))

        assertFalse(NetworkAccess.isPrivateOrLoopback("172.32.0.1"))
        assertFalse(NetworkAccess.isPrivateOrLoopback("8.8.8.8"))
        assertFalse(NetworkAccess.isPrivateOrLoopback("example.com"))
        assertFalse(NetworkAccess.isPrivateOrLoopback("1.2.3.999"))
        assertFalse(NetworkAccess.isPrivateOrLoopback("999.999.999.999"))
        assertFalse(NetworkAccess.isPrivateOrLoopback(""))
    }

    @Test
    fun `Origin 只允许私有或回环 host 且端口必须匹配`() {
        assertTrue(NetworkAccess.isSameOrigin("http://localhost:8080", 8080))
        assertTrue(NetworkAccess.isSameOrigin("http://127.0.0.1:8080", 8080))
        assertTrue(NetworkAccess.isSameOrigin("http://192.168.1.5:8080", 8080))
        assertTrue(NetworkAccess.isSameOrigin("http://10.0.0.5:8080", 8080))
        assertTrue(NetworkAccess.isSameOrigin("http://172.16.0.1:8080", 8080))
        assertTrue(NetworkAccess.isSameOrigin("http://localhost", 80))
        assertTrue(NetworkAccess.isSameOrigin("https://localhost", 443))

        assertFalse(NetworkAccess.isSameOrigin("http://evil.test:8080", 8080))
        assertFalse(NetworkAccess.isSameOrigin("http://8.8.8.8:8080", 8080))
        assertFalse(NetworkAccess.isSameOrigin("http://172.32.0.1:8080", 8080))
        assertFalse(NetworkAccess.isSameOrigin("http://localhost:9090", 8080))
        assertFalse(NetworkAccess.isSameOrigin("http://localhost", 8080))
        assertFalse(NetworkAccess.isSameOrigin("https://localhost", 8080))
        assertFalse(NetworkAccess.isSameOrigin("file:///tmp/x", 8080))
    }
}
