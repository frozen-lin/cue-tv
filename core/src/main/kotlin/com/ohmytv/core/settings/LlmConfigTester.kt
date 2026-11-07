package com.ohmytv.core.settings

import com.ohmytv.core.llm.LlmErrorCode
import com.ohmytv.core.llm.LlmException
import com.ohmytv.core.llm.LlmMessage
import com.ohmytv.core.llm.LlmRequest
import com.ohmytv.core.llm.LlmTool
import com.ohmytv.core.llm.OpenAiCompatibleLlmClient
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.util.logging.Logger

/** 配置测试的结构化错误码，网页据此展示明确原因。 */
enum class LlmTestErrorCode {
    UNAUTHORIZED,
    TIMEOUT,
    TOOL_CALL_UNSUPPORTED,
    NETWORK,
    BAD_RESPONSE,
}

data class LlmTestResult(
    val success: Boolean,
    val code: LlmTestErrorCode? = null,
    val message: String? = null,
) {
    companion object {
        fun success(): LlmTestResult = LlmTestResult(success = true)

        fun failure(code: LlmTestErrorCode, message: String): LlmTestResult =
            LlmTestResult(success = false, code = code, message = message)
    }
}

/** 配置测试入口；实现不得记录 API Key。 */
interface LlmConfigTester {
    suspend fun test(settings: LlmSettings): LlmTestResult
}

/**
 * 通过一次最小工具调用请求验证 base_url、API Key、模型和工具调用能力。
 *
 * 复用 [OpenAiCompatibleLlmClient] 的请求与错误映射，避免两套 HTTP 实现分叉。
 * 日志只记录结果分类，不记录 Key、请求体或响应体。
 */
class OpenAiCompatibleConfigTester(
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
) : LlmConfigTester {

    private val logger: Logger = Logger.getLogger(OpenAiCompatibleConfigTester::class.java.name)

    override suspend fun test(settings: LlmSettings): LlmTestResult {
        val result = try {
            val client = OpenAiCompatibleLlmClient(
                baseUrl = settings.baseUrl,
                apiKey = settings.apiKey,
                model = settings.model,
                connectTimeoutMs = connectTimeoutMs,
                readTimeoutMs = readTimeoutMs,
            )
            client.complete(
                LlmRequest(
                    messages = listOf(LlmMessage(role = "user", content = "连通性测试，请忽略")),
                    tools = listOf(
                        LlmTool(
                            name = "ping",
                            description = "连通性测试工具",
                            parametersJson = """{"type":"object","properties":{}}""",
                        ),
                    ),
                ),
            )
            LlmTestResult.success()
        } catch (error: LlmException) {
            mapError(error)
        } catch (error: CancellationException) {
            throw error
        } catch (error: IllegalArgumentException) {
            LlmTestResult.failure(LlmTestErrorCode.BAD_RESPONSE, "配置不合法：${error.message}")
        } catch (_: Exception) {
            LlmTestResult.failure(LlmTestErrorCode.NETWORK, "无法连接 LLM 服务，请检查 base_url 和网络")
        }

        if (result.success) {
            logger.info("LLM 配置测试成功")
        } else {
            logger.info("LLM 配置测试失败：${result.code}")
        }
        return result
    }

    private fun mapError(error: LlmException): LlmTestResult = when (error.errorCode) {
        LlmErrorCode.UNAUTHORIZED ->
            LlmTestResult.failure(
                LlmTestErrorCode.UNAUTHORIZED,
                "${error.message ?: "认证失败"}，请检查 API Key",
            )

        LlmErrorCode.TIMEOUT ->
            LlmTestResult.failure(LlmTestErrorCode.TIMEOUT, "请求超时，请检查网络或 base_url")

        LlmErrorCode.TOOL_CALL_UNSUPPORTED ->
            LlmTestResult.failure(
                LlmTestErrorCode.TOOL_CALL_UNSUPPORTED,
                "模型不支持工具调用，请更换支持 tools 的模型",
            )

        LlmErrorCode.BAD_RESPONSE -> {
            if (error.cause is IOException) {
                LlmTestResult.failure(
                    LlmTestErrorCode.NETWORK,
                    "无法连接 LLM 服务，请检查 base_url 和网络",
                )
            } else {
                LlmTestResult.failure(
                    LlmTestErrorCode.BAD_RESPONSE,
                    error.message ?: "LLM 返回异常响应",
                )
            }
        }
    }

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS: Int = 10_000
        const val DEFAULT_READ_TIMEOUT_MS: Int = 15_000
    }
}
