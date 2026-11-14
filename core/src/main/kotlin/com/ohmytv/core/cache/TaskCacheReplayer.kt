package com.ohmytv.core.cache

import com.ohmytv.core.agent.AgentExecutionPath
import com.ohmytv.core.agent.AgentOutcome
import com.ohmytv.core.agent.AgentProgress
import com.ohmytv.core.agent.AgentToolCall
import com.ohmytv.core.agent.AgentToolResult
import com.ohmytv.core.agent.DangerousActionClassifier
import com.ohmytv.core.agent.DangerousActionSemantics
import com.ohmytv.core.audit.AuditEvent
import com.ohmytv.core.audit.AuditEventType
import com.ohmytv.core.audit.AuditLogger
import com.ohmytv.core.audit.AuditPath
import com.ohmytv.core.audit.NoopAuditLogger
import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 快路径回放结果。 */
sealed interface TaskCacheReplayResult {
    data class Success(
        val steps: List<AgentProgress>,
        val mediaState: MediaState?,
        val result: TaskCacheResult,
    ) : TaskCacheReplayResult

    data class Fallback(val reason: String) : TaskCacheReplayResult
}

/**
 * 按缓存步骤回放成功路径。
 *
 * 每一步都重新观测并解析选择器；任何一步选择器失效、期望锚点不匹配、
 * 工具执行失败或参数仍含未填充变量，都立即返回 [TaskCacheReplayResult.Fallback]，
 * 由 AgentLoop 回到慢路径，绝不继续盲点。
 */
class TaskCacheReplayer(
    private val device: DeviceGateway,
    private val execute: suspend (AgentToolCall, Observation) -> AgentToolResult,
    /** 快路径每一步都写审计；默认不记录，保持既有调用方行为。 */
    private val auditLogger: AuditLogger = NoopAuditLogger,
    private val clock: () -> Long = { System.currentTimeMillis() },
    /** 激活插件声明的危险语义；回放与写入缓存使用同一套判断。 */
    private val dangerousSemantics: List<DangerousActionSemantics> = emptyList(),
) {

    suspend fun replay(
        entry: TaskCacheEntry,
        variables: Map<String, String>,
        initialObservation: Observation? = null,
        isActive: () -> Boolean = { true },
        remainingMs: () -> Long = { Long.MAX_VALUE },
    ): TaskCacheReplayResult {
        val screenSize = runCatching { device.status().screenSize }.getOrNull()
        var observation = initialObservation
            ?: safeObserve()
            ?: return TaskCacheReplayResult.Fallback("无法读取电视界面")
        var mediaState = safeMediaState()
        val steps = mutableListOf<AgentProgress>()

        entry.steps.forEachIndexed { index, step ->
            if (!isActive()) {
                return TaskCacheReplayResult.Fallback("任务已取消")
            }
            if (remainingMs() <= 0) {
                return TaskCacheReplayResult.Fallback("任务执行超时")
            }
            if (step.toolName != "launch_app" &&
                observation.packageName != null &&
                observation.packageName != entry.targetPackageName
            ) {
                return TaskCacheReplayResult.Fallback("当前前台应用不是目标应用")
            }
            if (step.anchor != null && !step.anchor.matches(observation, mediaState)) {
                return TaskCacheReplayResult.Fallback("第 ${index + 1} 步期望锚点不匹配")
            }
            val node = step.selector?.resolve(observation, screenSize)
            if (step.selector != null && node == null) {
                return TaskCacheReplayResult.Fallback("第 ${index + 1} 步选择器无法解析")
            }
            if (step.selector == null && step.toolName in NODE_TOOLS) {
                return TaskCacheReplayResult.Fallback("第 ${index + 1} 步缺少可解析选择器")
            }
            var arguments = substituteArguments(step.arguments, variables)
                ?: return TaskCacheReplayResult.Fallback("第 ${index + 1} 步存在未填充变量")
            if (node != null && step.toolName in NODE_TOOLS) {
                arguments = withNodeId(arguments, node.nodeId)
            }
            val call = AgentToolCall(name = step.toolName, arguments = arguments)
            // 回放时界面可能已变化，焦点或目标节点可能变成危险按钮；
            // 每一步都必须重新分类，命中时立即回退慢路径走确认门。
            val danger = DangerousActionClassifier.classify(call, observation, dangerousSemantics)
            if (danger != null) {
                return TaskCacheReplayResult.Fallback(
                    "第 ${index + 1} 步命中危险动作：${danger.reason}",
                )
            }
            val result = execute(call, observation)
            auditLogger.log(
                AuditEvent(
                    timestampMs = clock(),
                    path = AuditPath.FAST,
                    type = AuditEventType.ACTION,
                    step = index + 1,
                    tool = step.toolName,
                    resultSummary = result.summary,
                    success = result.success,
                ),
            )
            if (result.terminal != null) {
                return TaskCacheReplayResult.Fallback("第 ${index + 1} 步包含终止动作")
            }
            if (!result.success) {
                return TaskCacheReplayResult.Fallback(
                    "第 ${index + 1} 步工具执行失败：${result.summary}",
                )
            }
            val after = result.observation
                ?: safeObserve()
                ?: return TaskCacheReplayResult.Fallback("第 ${index + 1} 步后无法读取界面")
            if (after.error != null) {
                return TaskCacheReplayResult.Fallback("第 ${index + 1} 步后界面读取失败")
            }
            observation = after
            mediaState = result.mediaState ?: safeMediaState()
            steps += AgentProgress(
                step = index + 1,
                toolName = step.toolName,
                summary = result.summary,
                outcome = AgentOutcome.A,
                mediaState = mediaState,
                path = AgentExecutionPath.FAST_PATH_HIT,
            )
        }

        if (entry.finalAnchor != null && !entry.finalAnchor.matches(observation, mediaState)) {
            return TaskCacheReplayResult.Fallback("最终期望锚点不匹配")
        }
        val result = substituteResult(entry.result, variables, mediaState)
        if (result.summary.contains("{{") ||
            result.title?.contains("{{") == true ||
            result.source?.contains("{{") == true
        ) {
            return TaskCacheReplayResult.Fallback("结果模板存在未填充变量")
        }
        return TaskCacheReplayResult.Success(
            steps = steps,
            mediaState = mediaState,
            result = result,
        )
    }

    private fun substituteResult(
        result: TaskCacheResult,
        variables: Map<String, String>,
        mediaState: MediaState?,
    ): TaskCacheResult = TaskCacheResult(
        summary = substituteText(result.summary, variables),
        title = substituteVariable(result.title, "title", variables),
        source = substituteVariable(result.source, "source", variables),
        episode = variables["episode"]?.toEpisodeOrNull() ?: result.episode,
        playbackState = mediaState?.playbackState?.name?.lowercase() ?: result.playbackState,
    )

    private fun substituteVariable(
        value: String?,
        key: String,
        variables: Map<String, String>,
    ): String? {
        if (value == null) {
            return null
        }
        val variable = variables[key]
        return if (value == "{{$key}}") variable else value
    }

    private fun substituteArguments(
        arguments: JsonObject,
        variables: Map<String, String>,
    ): JsonObject? {
        val substituted = substituteElement(arguments, variables) as? JsonObject ?: return null
        if (substituted.toString().contains("{{")) {
            return null
        }
        return substituted
    }

    private fun substituteElement(element: JsonElement, variables: Map<String, String>): JsonElement =
        when (element) {
            is JsonObject -> JsonObject(element.mapValues { (_, value) ->
                substituteElement(value, variables)
            })

            is JsonArray -> JsonArray(element.map { substituteElement(it, variables) })
            is JsonPrimitive -> if (element.isString) {
                JsonPrimitive(substituteText(element.content, variables))
            } else {
                element
            }
        }

    private fun substituteText(text: String, variables: Map<String, String>): String {
        var result = text
        variables.forEach { (key, value) ->
            result = result.replace("{{$key}}", value)
        }
        return result
    }

    private fun withNodeId(arguments: JsonObject, nodeId: String): JsonObject {
        val filtered = arguments.filterKeys { it != "nodeId" && it != "x" && it != "y" }
        return JsonObject(filtered + ("nodeId" to JsonPrimitive(nodeId)))
    }

    private suspend fun safeObserve(): Observation? = try {
        device.observe()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private suspend fun safeMediaState(): MediaState? = try {
        device.mediaState()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private companion object {
        val NODE_TOOLS = setOf("tap", "set_text")
    }
}
