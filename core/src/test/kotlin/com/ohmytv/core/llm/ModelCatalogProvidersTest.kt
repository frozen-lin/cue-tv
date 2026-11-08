package com.ohmytv.core.llm

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModelCatalogProvidersTest {

    @Test
    fun `厂商默认端点与模型目录地址符合官方文档`() {
        assertEquals(
            "https://api.deepseek.com/models",
            ModelCatalogProviders.modelCatalogUrl(ModelCatalogProviders.DEEPSEEK_ENDPOINT),
        )
        assertEquals(
            "https://api.minimax.cn/v1/models",
            ModelCatalogProviders.modelCatalogUrl(ModelCatalogProviders.MINIMAX_CHINA_ENDPOINT),
        )
        assertEquals(
            "https://api.minimax.io/v1/models",
            ModelCatalogProviders.modelCatalogUrl(ModelCatalogProviders.MINIMAX_INTERNATIONAL_ENDPOINT),
        )
        assertEquals(
            "https://api.siliconflow.cn/v1/models",
            ModelCatalogProviders.modelCatalogUrl(ModelCatalogProviders.SILICONFLOW_ENDPOINT),
        )
        assertEquals(
            "https://open.bigmodel.cn/api/paas/v4/models",
            ModelCatalogProviders.modelCatalogUrl(ModelCatalogProviders.ZHIPU_ENDPOINT),
        )
        assertEquals(
            "https://dashscope-us.aliyuncs.com/api/v1/models",
            ModelCatalogProviders.DASHSCOPE_US_NATIVE_ENDPOINT,
        )
    }

    @Test
    fun `优先按 providerId 识别厂商`() {
        assertEquals(
            ModelCatalogProvider.DEEPSEEK,
            ModelCatalogProviders.classify("deepseek", "https://api.example.test/v1"),
        )
        assertEquals(
            ModelCatalogProvider.DASHSCOPE,
            ModelCatalogProviders.classify("dashscope", "https://api.example.test/v1"),
        )
        assertEquals(
            ModelCatalogProvider.SILICONFLOW,
            ModelCatalogProviders.classify("siliconflow", "https://api.example.test/v1"),
        )
        assertEquals(
            ModelCatalogProvider.ZHIPU,
            ModelCatalogProviders.classify("zhipu", "https://api.example.test/v1"),
        )
        assertEquals(
            ModelCatalogProvider.MINIMAX,
            ModelCatalogProviders.classify("minimax", "https://api.example.test/v1"),
        )
    }

    @Test
    fun `缺少 providerId 时按端点主机识别厂商`() {
        assertEquals(
            ModelCatalogProvider.DASHSCOPE,
            ModelCatalogProviders.classify(
                null,
                "https://dashscope.aliyuncs.com/compatible-mode/v1",
            ),
        )
        assertEquals(
            ModelCatalogProvider.DASHSCOPE,
            ModelCatalogProviders.classify(
                null,
                "https://dashscope-us.aliyuncs.com/compatible-mode/v1",
            ),
        )
        assertEquals(
            ModelCatalogProvider.SILICONFLOW,
            ModelCatalogProviders.classify(null, "https://api.siliconflow.cn/v1"),
        )
        assertEquals(
            ModelCatalogProvider.ZHIPU,
            ModelCatalogProviders.classify(null, "https://open.bigmodel.cn/api/paas/v4"),
        )
        assertEquals(
            ModelCatalogProvider.MINIMAX,
            ModelCatalogProviders.classify(null, "https://api.minimax.io/v1"),
        )
        assertEquals(
            ModelCatalogProvider.MOONSHOT,
            ModelCatalogProviders.classify(null, "https://api.moonshot.cn/v1"),
        )
        assertEquals(
            ModelCatalogProvider.DEEPSEEK,
            ModelCatalogProviders.classify(null, "https://api.deepseek.com"),
        )
    }

    @Test
    fun `本地端点与自定义端点分开识别`() {
        assertEquals(
            ModelCatalogProvider.LOCAL,
            ModelCatalogProviders.classify(null, "http://192.168.1.10:11434/v1"),
        )
        assertEquals(
            ModelCatalogProvider.LOCAL,
            ModelCatalogProviders.classify(null, "http://localhost:1234/v1"),
        )
        assertEquals(
            ModelCatalogProvider.CUSTOM,
            ModelCatalogProviders.classify(null, "https://api.example.test/v1"),
        )
    }

    @Test
    fun `相似域名不会被识别为厂商端点`() {
        assertEquals(
            ModelCatalogProvider.CUSTOM,
            ModelCatalogProviders.classify(null, "https://dashscope.example.test/v1"),
        )
        assertEquals(
            ModelCatalogProvider.CUSTOM,
            ModelCatalogProviders.classify(null, "https://my-aliyuncs.test/v1"),
        )
        assertEquals(
            ModelCatalogProvider.CUSTOM,
            ModelCatalogProviders.classify(null, "https://api.siliconflow.cn.evil.test/v1"),
        )
    }

    @Test
    fun `Workspace ID 只接受 DNS 标签形式`() {
        assertTrue(ModelCatalogProviders.isValidWorkspaceId("ws-1"))
        assertTrue(ModelCatalogProviders.isValidWorkspaceId("1"))
        assertTrue(ModelCatalogProviders.isValidWorkspaceId("a".repeat(63)))
        assertFalse(ModelCatalogProviders.isValidWorkspaceId(""))
        assertFalse(ModelCatalogProviders.isValidWorkspaceId("bad/host"))
        assertFalse(ModelCatalogProviders.isValidWorkspaceId("-bad"))
        assertFalse(ModelCatalogProviders.isValidWorkspaceId("bad-"))
        assertFalse(ModelCatalogProviders.isValidWorkspaceId("a".repeat(64)))
    }

    @Test
    fun `模型目录地址不会重复追加 models`() {
        assertEquals(
            "https://api.example.test/v1/models",
            ModelCatalogProviders.modelCatalogUrl("https://api.example.test/v1/models/"),
        )
    }

    @Test
    fun `请求对象 toString 不包含 Key 明文`() {
        val request = ModelCatalogRequest(
            endpoint = "https://api.example.test/v1",
            apiKey = "super-secret-key",
        )

        kotlin.test.assertFalse(request.toString().contains("super-secret-key"))
        kotlin.test.assertTrue(request.toString().contains("****"))
    }

    @Test
    fun `DashScope 美国区域按端点识别`() {
        assertEquals(
            DashScopeRegion.US,
            ModelCatalogProviders.dashScopeRegion("https://dashscope-us.aliyuncs.com/compatible-mode/v1"),
        )
        assertEquals(
            DashScopeRegion.CHINA,
            ModelCatalogProviders.dashScopeRegion("https://dashscope.aliyuncs.com/compatible-mode/v1"),
        )
    }
}
