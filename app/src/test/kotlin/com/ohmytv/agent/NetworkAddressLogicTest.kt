package com.ohmytv.agent

import com.ohmytv.core.net.IpChangeTracker
import com.ohmytv.core.net.LanIpProvider
import com.ohmytv.core.net.PairingAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NetworkAddressLogicTest {

    @Test
    fun `IP 变化后二维码内容使用新地址`() {
        val provider = FakeLanIpProvider("192.168.1.5")
        val tracker = IpChangeTracker()
        val port = 8080
        val token = "pair-token"

        val first = tracker.update(provider.currentIpv4())
        val firstUrl = PairingAddress.build(first.current!!, port, token)
        assertEquals("http://192.168.1.5:8080/?pair=pair-token", firstUrl)

        provider.ip = "192.168.1.9"
        val second = tracker.update(provider.currentIpv4())
        assertTrue(second.changed)
        assertEquals(
            "http://192.168.1.9:8080/?pair=pair-token",
            PairingAddress.build(second.current!!, port, token),
        )
    }

    @Test
    fun `网络断开时二维码不再生成`() {
        val provider = FakeLanIpProvider("192.168.1.5")
        val tracker = IpChangeTracker()
        tracker.update(provider.currentIpv4())

        provider.ip = null
        val change = tracker.update(provider.currentIpv4())

        assertTrue(change.changed)
        assertEquals(null, change.current)
    }

    @Test
    fun `检测到的局域网地址必须是私有 IPv4`() {
        val ip = NetworkAddress.findLanIpv4()

        if (ip != null) {
            assertTrue(
                Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(ip),
                "局域网地址必须是 IPv4：$ip",
            )
            assertTrue(
                java.net.InetAddress.getByName(ip).isSiteLocalAddress,
                "二维码地址必须是私有网段：$ip",
            )
        }
    }

    private class FakeLanIpProvider(var ip: String?) : LanIpProvider {
        override fun currentIpv4(): String? = ip
    }
}
