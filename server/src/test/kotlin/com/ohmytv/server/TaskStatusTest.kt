package com.ohmytv.server

import com.ohmytv.protocol.ClientMessage
import com.ohmytv.protocol.ServerMessage
import io.ktor.server.testing.testApplication
import io.ktor.websocket.close
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TaskStatusTest {

    @Test
    fun `连接建立时推送 idle 任务状态`() = testApplication {
        val controller = startAgent()
        val cookie = pairingClient().pairAndGetCookie(controller)

        val ws = websocketClient().openSession(cookie)

        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())
        val status = assertIs<ServerMessage.TaskStatus>(
            ws.receiveMessage(includeTaskStatus = true),
        )
        assertEquals("idle", status.state)
        ws.close()
    }

    @Test
    fun `重连后可以继续看到当前任务状态`() = testApplication {
        val controller = startAgent()
        val cookie = pairingClient().pairAndGetCookie(controller)
        controller.updateTaskStatus("running", "第 3 步：observe")

        val first = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), first.receiveMessage())
        val firstStatus = assertIs<ServerMessage.TaskStatus>(
            first.receiveMessage(includeTaskStatus = true),
        )
        assertEquals("running", firstStatus.state)
        assertEquals("第 3 步：observe", firstStatus.detail)
        first.close()
        withTimeout(5_000) {
            while (controller.connection.value == TvConnectionState.CONNECTED) {
                delay(20)
            }
        }

        val second = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), second.receiveMessage())
        val secondStatus = assertIs<ServerMessage.TaskStatus>(
            second.receiveMessage(includeTaskStatus = true),
        )
        assertEquals("running", secondStatus.state)
        assertEquals("第 3 步：observe", secondStatus.detail)
        assertEquals(0L, secondStatus.updatedAtMillis)
        second.close()
    }

    @Test
    fun `LLM 未配置时任务状态变为 error`() = testApplication {
        val controller = startAgent()
        val cookie = pairingClient().pairAndGetCookie(controller)
        val ws = websocketClient().openSession(cookie)
        assertEquals(ServerMessage.State(state = "connected"), ws.receiveMessage())

        ws.sendClientMessage(ClientMessage.Text("打开影视仓"))

        assertIs<ServerMessage.State>(ws.receiveMessage())
        val error = assertIs<ServerMessage.Error>(ws.receiveMessage())
        assertEquals("LLM_NOT_CONFIGURED", error.code)
        assertEquals("error", controller.taskStatus.value.state)
        ws.close()
    }
}
