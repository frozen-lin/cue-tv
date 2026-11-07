package com.ohmytv.server

import com.ohmytv.testkit.FakeClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TvAgentControllerTest {
    private val clock = FakeClock()
    private val controller = TvAgentController(clock)

    @Test
    fun `已连接时新设备配对不会把状态改回等待连接`() {
        controller.redeemPairing(controller.issuePairingToken().token, "10.0.0.2")
        controller.onConnectionOpened()
        assertEquals(TvConnectionState.CONNECTED, controller.connection.value)

        val second = controller.redeemPairing(controller.issuePairingToken().token, "10.0.0.3")

        assertIs<PairingOutcome.Success>(second)
        assertEquals(TvConnectionState.CONNECTED, controller.connection.value)
    }

    @Test
    fun `配对成功后会立即更换二维码令牌`() {
        val firstToken = controller.issuePairingToken().token

        controller.redeemPairing(firstToken, "10.0.0.2")

        val refreshedToken = controller.pairingToken.value
        assertTrue(refreshedToken != null && refreshedToken != firstToken)
    }

    @Test
    fun `连接关闭后状态变为已断开`() {
        controller.redeemPairing(controller.issuePairingToken().token, "10.0.0.2")
        controller.onConnectionOpened()

        controller.onConnectionClosed("测试断开")

        assertEquals(TvConnectionState.DISCONNECTED, controller.connection.value)
    }

    @Test
    fun `新连接接管后旧连接关闭不会改回断开`() {
        controller.redeemPairing(controller.issuePairingToken().token, "10.0.0.2")
        assertTrue(controller.beginControl(sessionId = "session-1", connectionId = "conn-1"))
        controller.onConnectionOpened()
        assertTrue(controller.beginControl(sessionId = "session-1", connectionId = "conn-2"))

        controller.endControl("conn-1")
        controller.onConnectionClosed("旧连接关闭")

        assertEquals(TvConnectionState.CONNECTED, controller.connection.value)
        assertFalse(controller.isControlOwner("conn-1"))
        assertTrue(controller.isControlOwner("conn-2"))
    }
}
