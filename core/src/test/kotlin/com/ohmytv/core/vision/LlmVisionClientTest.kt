package com.ohmytv.core.vision

import com.ohmytv.core.device.Screenshot
import com.ohmytv.core.llm.LlmClient
import com.ohmytv.core.llm.LlmRequest
import com.ohmytv.core.llm.LlmResponse
import com.ohmytv.core.llm.LlmMessage
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LlmVisionClientTest {

    private val screenshot = Screenshot(bytes = byteArrayOf(1, 2, 3))

    @Test
    fun `解析 JSON 描述与建议`() = runTest {
        val llm = QueueLlm("""{"description":"搜索页","suggestions":["点击搜索框"]}""")
        val client = LlmVisionClient(llm)

        val description = client.describe(screenshot, "确认界面")

        assertTrue(description.available)
        assertEquals("搜索页", description.description)
        assertEquals(listOf("点击搜索框"), description.suggestions)
    }

    @Test
    fun `解析失败时把整段文本当作描述`() = runTest {
        val llm = QueueLlm("电视停在影视仓首页")
        val client = LlmVisionClient(llm)

        val description = client.describe(screenshot, "确认界面")

        assertTrue(description.available)
        assertEquals("电视停在影视仓首页", description.description)
        assertTrue(description.suggestions.isEmpty())
    }

    @Test
    fun `截图请求携带 base64 图片`() = runTest {
        val llm = QueueLlm("""{"description":"首页","suggestions":[]}""")
        val client = LlmVisionClient(llm)

        client.describe(screenshot, "确认界面")

        val userMessage = llm.requests.single().messages.last()
        assertEquals("user", userMessage.role)
        assertEquals("data:image/png;base64,AQID", userMessage.imageDataUrl)
        assertTrue(userMessage.content!!.contains("确认界面"))
    }

    @Test
    fun `没有截图时返回结构化错误`() = runTest {
        val client = LlmVisionClient(QueueLlm("""{"description":"首页"}"""))

        val description = client.describe(Screenshot(bytes = null), "确认界面")

        assertFalse(description.available)
        assertEquals("没有获取到截图", description.error)
    }

    private class QueueLlm(private var content: String) : LlmClient {
        val requests = mutableListOf<LlmRequest>()

        override suspend fun complete(request: LlmRequest): LlmResponse {
            requests += request
            return LlmResponse(LlmMessage(role = "assistant", content = content))
        }
    }
}
