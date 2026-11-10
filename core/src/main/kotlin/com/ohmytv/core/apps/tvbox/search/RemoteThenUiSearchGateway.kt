package com.ohmytv.core.apps.tvbox.search

import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.search.SearchErrorCode
import com.ohmytv.core.search.SearchGateway
import com.ohmytv.core.search.SearchOutcome
import com.ohmytv.core.search.SearchSource
import com.ohmytv.core.search.SearchTransport
import com.ohmytv.core.search.SearchTransportError
import com.ohmytv.core.search.SearchTransportException
import kotlinx.coroutines.CancellationException

/**
 * 远程搜索优先、界面搜索兜底的编排器。
 *
 * 远程请求只重试一次地址切换；任何失败最多回退界面搜索一次。
 */
class RemoteThenUiSearchGateway(
    private val transport: SearchTransport,
    private val baseUrlProvider: SearchBaseUrlProvider,
    private val deviceGateway: DeviceGateway?,
    private val uiSearch: UiSearchExecutor? = null,
    private val poller: UiSearchPoller = UiSearchPoller(),
) : SearchGateway {
    override suspend fun search(keyword: String): SearchOutcome {
        val normalized = keyword.trim()
        if (normalized.isEmpty()) {
            return failure(SearchErrorCode.INVALID_KEYWORD, "搜索关键词不能为空", "请输入片名后再试。")
        }
        if (normalized.length > MAX_SEARCH_KEYWORD_LENGTH) {
            return failure(
                SearchErrorCode.INVALID_KEYWORD,
                "搜索关键词不能超过 $MAX_SEARCH_KEYWORD_LENGTH 个字符",
                "请缩短片名后再试。",
            )
        }
        if (normalized.any { it.isISOControl() }) {
            return failure(SearchErrorCode.INVALID_KEYWORD, "搜索关键词包含非法字符", "请重新输入片名。")
        }

        return when (val remote = requestRemote(normalized)) {
            is RemoteResult.Results -> success(
                state = remote.state,
                source = SearchSource.REMOTE,
                fallbackUsed = false,
            )

            is RemoteResult.Empty -> fallback(normalized)
            is RemoteResult.Failure -> fallback(normalized)
        }
    }

    private suspend fun requestRemote(keyword: String): RemoteResult {
        val urls = baseUrlProvider.baseUrls()
        if (urls.isEmpty()) {
            return RemoteResult.Failure(SearchErrorCode.REMOTE_UNAVAILABLE, "没有可用的搜索地址")
        }

        var lastError: SearchErrorCode = SearchErrorCode.REMOTE_UNAVAILABLE
        for (url in urls) {
            val response = try {
                transport.postForm("$url/action", mapOf("do" to "search", "word" to keyword))
            } catch (error: CancellationException) {
                throw error
            } catch (error: SearchTransportException) {
                when (error.error) {
                    SearchTransportError.CONNECTION_REFUSED -> {
                        // 只有连接拒绝才切换下一个地址；读超时不能重复 POST，避免触发两次搜索。
                        lastError = SearchErrorCode.REMOTE_UNAVAILABLE
                        continue
                    }

                    SearchTransportError.TIMEOUT -> {
                        return RemoteResult.Failure(SearchErrorCode.REMOTE_TIMEOUT, "远程搜索超时")
                    }

                    SearchTransportError.NETWORK,
                    SearchTransportError.IO,
                    -> return RemoteResult.Failure(
                        SearchErrorCode.REMOTE_UNAVAILABLE,
                        "无法连接影视仓搜索服务",
                    )
                }
            } catch (error: Exception) {
                return RemoteResult.Failure(SearchErrorCode.REMOTE_UNAVAILABLE, "远程搜索请求失败")
            }

            if (response.statusCode !in 200..299) {
                return RemoteResult.Failure(
                    SearchErrorCode.REMOTE_REJECTED,
                    "远程搜索返回 HTTP ${response.statusCode}",
                )
            }
            if (!response.body.trim().equals(REMOTE_ACCEPTED_BODY, ignoreCase = true)) {
                return RemoteResult.Failure(
                    SearchErrorCode.REMOTE_REJECTED,
                    "影视仓没有接受远程搜索请求",
                )
            }

            return pollRemoteUi()
        }

        return RemoteResult.Failure(lastError, "无法连接影视仓搜索服务")
    }

    private suspend fun pollRemoteUi(): RemoteResult {
        val device = deviceGateway
            ?: return RemoteResult.Failure(SearchErrorCode.DEVICE_UNAVAILABLE, "没有可用的电视控制通道")

        val polls = poller.poll { device.observe() }
        return when (polls.status) {
            UiPollStatus.RESULTS, UiPollStatus.COUNT_ONLY -> RemoteResult.Results(polls.state)
            UiPollStatus.EMPTY -> RemoteResult.Empty(polls.state)
            UiPollStatus.NOT_FOUND -> RemoteResult.Empty(polls.state)
        }
    }

    private suspend fun fallback(keyword: String): SearchOutcome {
        val executor = uiSearch ?: return failure(
            SearchErrorCode.DEVICE_UNAVAILABLE,
            "远程搜索失败，且没有可用的界面控制通道",
            ENABLE_CHANNEL_SUGGESTION,
        )

        val attempt = try {
            executor.search(keyword)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            return failure(
                SearchErrorCode.UI_FALLBACK_FAILED,
                "界面搜索失败",
                "请确认影视仓停在首页或搜索页后重试。",
                fallbackUsed = true,
            )
        }

        return when (attempt) {
            is UiSearchAttempt.Completed -> success(
                state = attempt.state,
                source = SearchSource.UI,
                fallbackUsed = true,
            )

            is UiSearchAttempt.Empty -> failure(
                SearchErrorCode.EMPTY_RESULT,
                "未找到相关结果",
                "请更换关键词，或检查影视仓的搜索源是否可用。",
                fallbackUsed = true,
            )

            is UiSearchAttempt.Failed -> failure(
                attempt.errorCode,
                attempt.message,
                attempt.suggestion,
                fallbackUsed = true,
            )
        }
    }

    private fun success(
        state: SearchUiSnapshot,
        source: SearchSource,
        fallbackUsed: Boolean,
    ): SearchOutcome = SearchOutcome(
        success = true,
        resultCount = state.resultCount,
        totalSources = state.totalSources,
        cards = state.cards,
        fallbackUsed = fallbackUsed,
        source = source,
    )

    private fun failure(
        errorCode: SearchErrorCode,
        message: String,
        suggestion: String?,
        fallbackUsed: Boolean = false,
    ): SearchOutcome = SearchOutcome(
        success = false,
        message = message,
        suggestion = suggestion,
        errorCode = errorCode,
        fallbackUsed = fallbackUsed,
        source = SearchSource.NONE,
    )

    private sealed interface RemoteResult {
        data class Results(val state: SearchUiSnapshot) : RemoteResult

        data class Empty(val state: SearchUiSnapshot?) : RemoteResult

        data class Failure(val errorCode: SearchErrorCode, val message: String) : RemoteResult
    }

    private companion object {
        const val MAX_SEARCH_KEYWORD_LENGTH: Int = 100
        const val REMOTE_ACCEPTED_BODY: String = "ok"
        const val ENABLE_CHANNEL_SUGGESTION: String =
            "请在电视上启用无障碍服务，或安装并授权 Shizuku 后重试。"
    }
}
