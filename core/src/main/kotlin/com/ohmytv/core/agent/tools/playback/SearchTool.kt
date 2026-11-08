package com.ohmytv.core.agent.tools.playback

import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.tools.AgentTool
import com.ohmytv.core.agent.tools.agentToolSpec
import com.ohmytv.core.agent.tools.failure
import com.ohmytv.core.agent.tools.putString
import com.ohmytv.core.agent.tools.redact
import com.ohmytv.core.agent.tools.stringOrNull
import com.ohmytv.core.agent.tools.validateKeyword
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.SensitiveTextRedactor
import com.ohmytv.core.llm.LlmTool
import com.ohmytv.core.search.SearchGateway
import kotlinx.serialization.json.JsonObject

/** 调用影视仓远程搜索。 */
internal class SearchTool(
    private val search: SearchGateway?,
) : AgentTool {
    override val name: String = NAME
    override val spec: LlmTool = SPEC

    override suspend fun execute(arguments: JsonObject, observation: Observation): AgentToolResult {
        val keyword = arguments.stringOrNull("keyword")
            ?: return failure(NAME, "缺少关键词")
        validateKeyword(keyword)?.let { return failure(NAME, it) }
        val gateway = search ?: return failure(NAME, "搜索服务未初始化")
        val outcome = gateway.search(keyword)
        if (!outcome.success) {
            return AgentToolResult(
                toolName = NAME,
                success = false,
                summary = redact(outcome.message ?: "搜索失败"),
            )
        }
        val titles = outcome.cards.take(3).mapNotNull {
            SensitiveTextRedactor.redact(it.title)
        }
        val summary = buildString {
            append("搜索到 ${outcome.resultCount ?: outcome.cards.size}")
            append("/${outcome.totalSources ?: outcome.cards.size} 个结果")
            if (titles.isNotEmpty()) {
                append("：")
                append(titles.joinToString("、"))
            }
        }
        return AgentToolResult(NAME, success = true, summary = redact(summary))
    }

    companion object {
        const val NAME = "search"

        val SPEC: LlmTool = agentToolSpec(
            name = NAME,
            description = "调用影视仓远程搜索。",
            required = listOf("keyword"),
        ) {
            putString("keyword", "中文片名，最多 100 字")
        }
    }
}
