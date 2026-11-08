package com.ohmytv.core.llm

import com.ohmytv.core.settings.LlmEndpoint
import com.ohmytv.core.settings.LlmSettings
import java.net.URI

/** 模型目录拉取的请求参数；API Key 只在内存中传递，不得写入日志。 */
data class ModelCatalogRequest(
    val endpoint: String,
    val apiKey: String = "",
    val providerId: String? = null,
    /** DashScope 原生列表接口需要的工作区 ID；美国区域不使用。 */
    val workspaceId: String? = null,
) {
    /** 避免 data class 默认 toString 把 API Key 明文带进日志或异常信息。 */
    override fun toString(): String =
        "ModelCatalogRequest(endpoint=$endpoint, apiKey=${LlmSettings.maskApiKey(apiKey)}, " +
            "providerId=$providerId, workspaceId=$workspaceId)"
}

/** 模型目录的结构化错误分类，服务端据此给出可手输的提示。 */
enum class ModelCatalogErrorCode {
    UNAUTHORIZED,
    TIMEOUT,
    NETWORK,
    BAD_RESPONSE,
    TOO_LARGE,
    EMPTY_CATALOG,
    MANUAL_INPUT_REQUIRED,
}

/** 模型目录拉取失败。消息中不得包含 API Key 或请求头。 */
class ModelCatalogException(
    val errorCode: ModelCatalogErrorCode,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** 模型目录客户端抽象；实现只返回模型 id。 */
interface ModelCatalogClient {
    suspend fun listModels(request: ModelCatalogRequest): List<String>
}

/** 厂商差异分类，用于决定查询参数和回退策略。 */
enum class ModelCatalogProvider {
    DEEPSEEK,
    DASHSCOPE,
    SILICONFLOW,
    ZHIPU,
    MINIMAX,
    MOONSHOT,
    LOCAL,
    CUSTOM,
}

/** DashScope 原生列表接口的地区。 */
enum class DashScopeRegion {
    CHINA,
    US,
}

/** DashScope 原生模型列表地址解析；测试可注入本地服务器地址。 */
fun interface DashScopeNativeEndpointResolver {
    fun resolve(workspaceId: String?, region: DashScopeRegion): String?
}

/**
 * 内置厂商的默认端点与识别规则。
 *
 * 端点常量供厂商预设和测试共用；[classify] 优先信任 providerId，
 * 缺失时再按端点主机推断，避免用户手填端点时失去厂商差异。
 */
object ModelCatalogProviders {
    const val DEEPSEEK: String = "deepseek"
    const val DASHSCOPE: String = "dashscope"
    const val SILICONFLOW: String = "siliconflow"
    const val ZHIPU: String = "zhipu"
    const val MINIMAX: String = "minimax"
    const val MOONSHOT: String = "moonshot"

    const val DEEPSEEK_ENDPOINT: String = "https://api.deepseek.com"
    const val DASHSCOPE_COMPATIBLE_ENDPOINT: String =
        "https://dashscope.aliyuncs.com/compatible-mode/v1"
    const val DASHSCOPE_US_NATIVE_ENDPOINT: String =
        "https://dashscope-us.aliyuncs.com/api/v1/models"
    const val SILICONFLOW_ENDPOINT: String = "https://api.siliconflow.cn/v1"
    const val ZHIPU_ENDPOINT: String = "https://open.bigmodel.cn/api/paas/v4"
    const val MOONSHOT_ENDPOINT: String = "https://api.moonshot.cn/v1"
    const val MINIMAX_CHINA_ENDPOINT: String = "https://api.minimax.cn/v1"
    const val MINIMAX_INTERNATIONAL_ENDPOINT: String = "https://api.minimax.io/v1"

    /** 端点末尾追加 `/models`；DeepSeek 预设不带 `/v1`，结果即 `https://api.deepseek.com/models`。 */
    fun modelCatalogUrl(endpoint: String): String {
        val trimmed = endpoint.trim().trimEnd('/')
        return if (trimmed.endsWith("/models")) trimmed else "$trimmed/models"
    }

    fun classify(providerId: String?, endpoint: String): ModelCatalogProvider {
        val normalized = providerId?.trim()?.lowercase().orEmpty()
        when {
            normalized == "deepseek" -> return ModelCatalogProvider.DEEPSEEK
            normalized == "dashscope" || normalized == "dashscope-us" ||
                normalized == "bailian" || normalized == "aliyun" ->
                return ModelCatalogProvider.DASHSCOPE

            normalized == "siliconflow" -> return ModelCatalogProvider.SILICONFLOW
            normalized == "zhipu" || normalized == "bigmodel" -> return ModelCatalogProvider.ZHIPU
            normalized == "minimax" || normalized.startsWith("minimax-") ->
                return ModelCatalogProvider.MINIMAX

            normalized == "moonshot" || normalized == "kimi" -> return ModelCatalogProvider.MOONSHOT
            normalized == "ollama" || normalized == "lmstudio" || normalized == "vllm" ->
                return ModelCatalogProvider.LOCAL

            normalized == "custom" -> return ModelCatalogProvider.CUSTOM
        }
        val host = runCatching { URI(endpoint.trim()).host?.lowercase() }.getOrNull().orEmpty()
        return when {
            "dashscope" in host || "aliyuncs" in host -> ModelCatalogProvider.DASHSCOPE
            "siliconflow" in host -> ModelCatalogProvider.SILICONFLOW
            "bigmodel" in host -> ModelCatalogProvider.ZHIPU
            "deepseek" in host -> ModelCatalogProvider.DEEPSEEK
            "minimax" in host -> ModelCatalogProvider.MINIMAX
            "moonshot" in host -> ModelCatalogProvider.MOONSHOT
            LlmEndpoint.isLocal(endpoint) -> ModelCatalogProvider.LOCAL
            else -> ModelCatalogProvider.CUSTOM
        }
    }

    fun dashScopeRegion(endpoint: String): DashScopeRegion {
        val host = runCatching { URI(endpoint.trim()).host?.lowercase() }.getOrNull().orEmpty()
        return if ("dashscope-us" in host) DashScopeRegion.US else DashScopeRegion.CHINA
    }
}

/** Workspace ID 只允许字母、数字和连字符，避免拼接进主机时被注入。 */
private val WORKSPACE_ID_PATTERN = Regex("^[A-Za-z0-9-]{1,64}$")

/** DashScope 原生模型列表默认地址；缺少合法 Workspace ID 时返回 null。 */
internal fun defaultDashScopeNativeEndpoint(
    workspaceId: String?,
    region: DashScopeRegion,
): String? = when (region) {
    DashScopeRegion.US -> ModelCatalogProviders.DASHSCOPE_US_NATIVE_ENDPOINT
    DashScopeRegion.CHINA -> workspaceId
        ?.trim()
        ?.takeIf { WORKSPACE_ID_PATTERN.matches(it) }
        ?.let { "https://$it.cn-beijing.maas.aliyuncs.com/api/v1/models" }
}
