package com.ohmytv.core.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LlmProfileResolverTest {

    private val existing = LlmProfile(
        id = "p1",
        name = "公司 Key",
        endpoint = "https://api.example.test/v1",
        apiKey = "saved-key",
        model = "model-a",
    )

    private fun request(
        endpoint: String = existing.endpoint,
        apiKey: String = "",
        model: String = "model-b",
    ): LlmProfile = existing.copy(endpoint = endpoint, apiKey = apiKey, model = model)

    @Test
    fun `同一主机留空 Key 时沿用旧 Key`() {
        val resolved = LlmProfileResolver.resolve(
            requested = request(endpoint = "https://api.example.test/v2"),
            existing = existing,
        )

        assertEquals("saved-key", resolved.profile.apiKey)
        assertNull(resolved.validationError())
    }

    @Test
    fun `更换主机且 Key 为空时拒绝复用旧 Key`() {
        val resolved = LlmProfileResolver.resolve(
            requested = request(endpoint = "https://other.example.test/v1"),
            existing = existing,
        )

        assertEquals("", resolved.profile.apiKey)
        assertTrue(resolved.keyHostMismatch)
        val error = assertNotNull(resolved.validationError())
        assertTrue(error.contains("重新填写 API Key"))
    }

    @Test
    fun `更换端口视为不同主机`() {
        val resolved = LlmProfileResolver.resolve(
            requested = request(endpoint = "https://api.example.test:8443/v1"),
            existing = existing,
        )

        assertTrue(resolved.keyHostMismatch)
        assertNotNull(resolved.validationError())
    }

    @Test
    fun `更换 scheme 视为不同主机`() {
        val resolved = LlmProfileResolver.resolve(
            requested = request(endpoint = "http://api.example.test/v1"),
            existing = existing,
        )

        assertTrue(resolved.keyHostMismatch)
        assertNotNull(resolved.validationError())
    }

    @Test
    fun `更换主机并重新输入 Key 时允许保存`() {
        val resolved = LlmProfileResolver.resolve(
            requested = request(
                endpoint = "https://other.example.test/v1",
                apiKey = "new-key",
            ),
            existing = existing,
        )

        assertEquals("new-key", resolved.profile.apiKey)
        assertFalse(resolved.keyHostMismatch)
        assertNull(resolved.validationError())
    }

    @Test
    fun `切换到本地端点时丢弃旧 Key 且允许空 Key`() {
        val resolved = LlmProfileResolver.resolve(
            requested = request(
                endpoint = "http://192.168.1.10:11434/v1",
                apiKey = "",
                model = "qwen2.5",
            ),
            existing = existing,
        )

        assertEquals("", resolved.profile.apiKey)
        assertFalse(resolved.keyHostMismatch)
        assertNull(resolved.validationError())
    }

    @Test
    fun `新建本地档案允许空 Key`() {
        val local = LlmProfile(
            id = "local",
            name = "本地",
            endpoint = "http://127.0.0.1:1234/v1",
            apiKey = "",
            model = "local-model",
        )

        val resolved = LlmProfileResolver.resolve(local, existing = null)

        assertFalse(resolved.keyHostMismatch)
        assertNull(resolved.validationError())
    }

    @Test
    fun `新建云端档案空 Key 被拒绝`() {
        val cloud = LlmProfile(
            id = "cloud",
            name = "云端",
            endpoint = "https://api.example.test/v1",
            apiKey = "",
            model = "model-a",
        )

        val resolved = LlmProfileResolver.resolve(cloud, existing = null)

        assertFalse(resolved.keyHostMismatch)
        val error = assertNotNull(resolved.validationError())
        assertTrue(error.contains("API Key"))
    }

    @Test
    fun `解析时去除首尾空白并保留厂商信息`() {
        val resolved = LlmProfileResolver.resolve(
            requested = existing.copy(
                name = "  公司 Key  ",
                endpoint = "  https://api.example.test/v1  ",
                apiKey = "  saved-key  ",
                model = "  model-a  ",
            ),
            existing = existing,
        )

        assertEquals("公司 Key", resolved.profile.name)
        assertEquals("https://api.example.test/v1", resolved.profile.endpoint)
        assertEquals("saved-key", resolved.profile.apiKey)
        assertEquals("model-a", resolved.profile.model)
        assertEquals(existing.providerId, resolved.profile.providerId)
    }

    @Test
    fun `档案标识和名称不能为空`() {
        assertTrue(
            LlmProfileResolver.resolve(existing.copy(id = " "), existing = null)
                .validationError()!!
                .contains("档案 ID"),
        )
        assertTrue(
            LlmProfileResolver.resolve(existing.copy(name = " "), existing = null)
                .validationError()!!
                .contains("档案名称"),
        )
    }

    @Test
    fun `非法端点空模型和超长 Key 被拒绝`() {
        assertTrue(
            LlmProfileResolver.resolve(
                existing.copy(endpoint = "ftp://api.example.test"),
                existing = null,
            ).validationError()!!.contains("http"),
        )
        assertTrue(
            LlmProfileResolver.resolve(
                existing.copy(model = " "),
                existing = null,
            ).validationError()!!.contains("模型"),
        )
        assertTrue(
            LlmProfileResolver.resolve(
                existing.copy(apiKey = "k".repeat(LlmSettingsValidator.MAX_API_KEY_LENGTH + 1)),
                existing = null,
            ).validationError()!!.contains("API Key 过长"),
        )
    }
}
