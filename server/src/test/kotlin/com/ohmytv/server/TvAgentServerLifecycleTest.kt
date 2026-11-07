package com.ohmytv.server

import com.ohmytv.testkit.FakeClock
import java.net.ServerSocket
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TvAgentServerLifecycleTest {
    @Test
    fun `端口被占用时暴露启动错误且不签发令牌`() {
        val occupied = ServerSocket(0)
        try {
            val config = TvAgentConfig(port = occupied.localPort)
            val controller = TvAgentController(FakeClock(), config)
            val server = TvAgentServer(controller, config)

            assertFailsWith<Exception> { server.start() }

            assertNotNull(controller.serverError.value)
            assertNull(controller.pairingToken.value)

            // stop 必须可重复调用，即使启动失败也不能抛异常。
            server.stop()
            server.stop()
        } finally {
            occupied.close()
        }
    }
}
