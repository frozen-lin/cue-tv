package com.ohmytv.server

import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.ServerMessage
import com.ohmytv.testkit.FakeClock
import io.ktor.server.testing.testApplication
import io.ktor.websocket.close
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * 心跳取代了旧的「30 秒无业务帧即关闭」。
 *
 * 判定全部走注入的 [FakeClock]，检查间隔调到几十毫秒只是让用例不必真的等；
 * 真实时间流逝不影响判定结果。
 */
class WebSocketHeartbeatTest {

    @Test
    fun `空闲连接靠心跳保持不会被服务端踢掉`() = testApplication {
        val clock = FakeClock()
        val controller = startAgent(
            clock = clock,
            heartbeatIntervalMillis = 10L,
            heartbeatTimeoutMillis = 60_000L,
        )
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())

        // 五分钟里没有任何业务帧，只有手机端定时心跳：每一步都小于心跳时限。
        repeat(10) {
            clock.advanceBy(30_000L)
            ws.sendClientMessage(ClientMessage.Ping)
            assertEquals(ServerMessage.Pong, ws.receiveMessage())
        }

        ws.sendClientMessage(ClientMessage.Text("很久以后仍然可用"))
        assertEquals(
            ServerMessage.State(state = "received", detail = "很久以后仍然可用"),
            ws.receiveMessage(),
        )
        ws.close()
    }

    @Test
    fun `心跳停止后僵死连接被服务端清理`() = testApplication {
        val clock = FakeClock()
        val controller = startAgent(
            clock = clock,
            heartbeatIntervalMillis = 10L,
            heartbeatTimeoutMillis = 60_000L,
        )
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())

        // 手机端断网后再没有心跳帧进来，服务端按注入时钟判定超时。
        clock.advanceBy(60_000L)

        val error = ws.receiveMessage()
        assertIs<ServerMessage.Error>(error)
        assertTrue(error.message.contains("心跳"))
        // 1001 表示可重连：手机端不需要重新扫码。
        val reason = withTimeout(5_000) { ws.closeReason.await() }
        assertEquals(1001.toShort(), reason?.code)
    }
}
