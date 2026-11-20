package com.ohmytv.server.commands
import com.ohmytv.server.support.ConnectionCommandLimiter

import com.ohmytv.core.apps.TargetAppResolution
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.search.SearchOutcome
import com.ohmytv.core.search.SearchSource
import com.ohmytv.protocol.DeviceLimits
import com.ohmytv.protocol.SearchCardDto
import com.ohmytv.protocol.SearchResultDto
import kotlinx.coroutines.CancellationException
import java.util.logging.Level
import java.util.logging.Logger

/** 控制字符包括换行、制表符和 DEL，避免把控制序列带进搜索接口。 */
private val CONTROL_CHARACTER_PATTERN = Regex("[\\u0000-\\u001F\\u007F]")

private const val MAX_SEARCHES_PER_SECOND: Int = 1

private val logger: Logger = Logger.getLogger(SearchCommandHandler::class.java.name)

/**
 * 搜索命令的协议边界：校验关键词、限流、调用搜索网关并把结果脱敏后映射为 DTO。
 */
internal class SearchCommandHandler(
    private val gateway: SearchGateway?,
    /** 面向用户的目标应用名；为空时回退中性词“目标应用”。 */
    private val targetAppName: String? = null,
    private val limiter: ConnectionCommandLimiter = ConnectionCommandLimiter(
        maxCommands = MAX_SEARCHES_PER_SECOND,
        windowMillis = 1_000L,
    ),
    /** 搜索完成后回调，播放命令据此复用结果。 */
    private val onOutcome: (String, SearchOutcome) -> Unit = { _, _ -> },
    /** 按当前目标插件取搜索网关；未注入时沿用装配期固定依赖。 */
    private val gatewayProvider: (String?) -> SearchGateway? = { gateway },
    /** 当前默认应用解析结果；未注入时没有插件上下文。 */
    private val resolutionProvider: () -> TargetAppResolution = { TargetAppResolution() },
) {
    fun validationError(keyword: String): String? = when {
        keyword.isEmpty() -> "搜索关键词不能为空"
        keyword.length > DeviceLimits.MAX_SEARCH_KEYWORD_LENGTH -> {
            "搜索关键词不能超过 ${DeviceLimits.MAX_SEARCH_KEYWORD_LENGTH} 个字符"
        }

        CONTROL_CHARACTER_PATTERN.containsMatchIn(keyword) -> "搜索关键词包含非法字符"
        else -> null
    }

    fun allow(nowMillis: Long): Boolean = limiter.allow(nowMillis)

    fun rateLimited(keyword: String): SearchResultDto = SearchResultDto(
        success = false,
        keyword = keyword,
        errorCode = "RATE_LIMITED",
        error = "搜索过于频繁，请稍后再试",
        suggestion = "请等待一秒后再试。",
    )

    suspend fun search(keyword: String): SearchResultDto {
        val resolution = resolutionProvider()
        val searchGateway = gatewayProvider(resolution.targetPlugin?.plugin?.id)
            ?: return SearchResultDto(
            success = false,
            keyword = keyword,
            errorCode = "UNAVAILABLE",
            error = "搜索服务未初始化",
            suggestion = "请重新启动电视端应用后重试。",
        )

        return try {
            val outcome = searchGateway.search(keyword)
            onOutcome(keyword, outcome)
            logger.info(
                "搜索完成 success=${outcome.success} count=${outcome.resultCount} " +
                    "fallback=${outcome.fallbackUsed}",
            )
            outcome.toDto(keyword)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            logger.log(Level.WARNING, "搜索执行失败", error)
            SearchResultDto(
                success = false,
                keyword = keyword,
                errorCode = "INTERNAL_ERROR",
                error = "搜索执行失败",
                suggestion = "请稍后重试，或检查${resolution.targetDisplayName ?: targetAppName ?: "目标应用"}是否正常运行。",
            )
        }
    }
}

/** 映射为网页 DTO，所有文本再次脱敏，避免把地址或凭证带出电视。 */
internal fun SearchOutcome.toDto(keyword: String): SearchResultDto = SearchResultDto(
    success = success,
    keyword = keyword,
    resultCount = resultCount,
    totalSources = totalSources,
    cards = cards.map { card ->
        SearchCardDto(
            title = SensitiveTextRedactor.redact(card.title).orEmpty(),
            source = SensitiveTextRedactor.redact(card.source),
            note = SensitiveTextRedactor.redact(card.note),
            nodeId = card.nodeId,
        )
    },
    fallbackUsed = fallbackUsed,
    source = if (source == SearchSource.NONE) null else source.name.lowercase(),
    errorCode = errorCode?.name,
    error = SensitiveTextRedactor.redact(message),
    suggestion = SensitiveTextRedactor.redact(suggestion),
)
