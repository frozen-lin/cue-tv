package com.ohmytv.core.agent

import com.ohmytv.core.device.MediaState
import com.ohmytv.core.device.Observation
import com.ohmytv.core.playback.PlaybackResult
import kotlinx.coroutines.async
import kotlinx.serialization.json.JsonObject

/**
 * Agent 单任务上限。所有值都必须为正数，避免出现无限循环。
 *
 * [plannerEnabled] 关闭时直接使用用户指令作为计划，便于低成本模型和测试。
 * [notetakerEnabled] 默认关闭，避免每次成功动作都额外调用一次 LLM。
 * [llmReflectionEnabled] 默认关闭，确定性反思优先。
 */
data class AgentConfig(
    val maxSteps: Int = 30,
    val totalTimeoutMs: Long = 300_000L,
    val maxConsecutiveNoChange: Int = 3,
    val maxConsecutiveFailure: Int = 3,
    val maxObservationHistory: Int = 8,
    val maxTurns: Int = 6,
    /** 推理模型单步耗时更长，超时需留足思考与工具调用时间。 */
    val llmTimeoutMs: Long = 60_000L,
    val confirmationTimeoutMs: Long = 15_000L,
    val plannerEnabled: Boolean = true,
    val notetakerEnabled: Boolean = false,
    val llmReflectionEnabled: Boolean = false,
    val maxActionHistory: Int = 20,
    val maxNotes: Int = 10,
) {
    init {
        require(maxSteps > 0) { "最大步数必须大于 0" }
        require(totalTimeoutMs > 0) { "总超时必须大于 0" }
        require(maxConsecutiveNoChange > 0) { "连续无变化上限必须大于 0" }
        require(maxConsecutiveFailure > 0) { "连续失败上限必须大于 0" }
        require(maxObservationHistory > 0) { "观测历史上限必须大于 0" }
        require(maxTurns > 0) { "对话轮次上限必须大于 0" }
        require(llmTimeoutMs > 0) { "LLM 超时必须大于 0" }
        require(confirmationTimeoutMs > 0) { "确认超时必须大于 0" }
        require(maxActionHistory > 0) { "动作历史上限必须大于 0" }
        require(maxNotes > 0) { "笔记上限必须大于 0" }
    }
}

/** 一次 Agent 任务。 */
data class AgentTask(
    val instruction: String,
    val conversationId: String,
    val startedAt: Long,
    val limits: AgentConfig = AgentConfig(),
    /** 最近若干轮对话；只包含展示字段，不包含播放地址或凭证。 */
    val conversationHistory: List<AgentTurn> = emptyList(),
)

/** 一轮已完成任务的摘要，用于追加指令引用上一轮上下文。 */
data class AgentTurn(
    val instruction: String,
    val summary: String,
    val success: Boolean,
    val title: String? = null,
    val source: String? = null,
    val episode: Int? = null,
    val playbackState: String? = null,
)

/** Agent 的结构化错误码。 */
enum class AgentErrorCode {
    INVALID_REQUEST,
    LLM_NOT_CONFIGURED,
    LLM_UNAUTHORIZED,
    LLM_TIMEOUT,
    LLM_TOOL_CALL_UNSUPPORTED,
    LLM_BAD_RESPONSE,
    STEP_LIMIT,
    TOTAL_TIMEOUT,
    NO_PROGRESS,
    REPEATED_FAILURE,
    CANCELLED,
    DEVICE_UNAVAILABLE,
    TOOL_FAILED,
    CONFIRMATION_DENIED,
    USER_INPUT_TIMEOUT,
    INTERNAL_ERROR,
}

/** 反思结果：A 符合预期，B 进入错误页面，C 无变化或失败。 */
enum class AgentOutcome {
    A,
    B,
    C,
}

/** 一次动作及其结果，用于提示词和反思。 */
data class AgentActionRecord(
    val step: Int,
    val toolName: String,
    val argumentsSummary: String,
    val resultSummary: String,
    val success: Boolean,
)

/**
 * Agent 的不可变状态池。每轮通过 [copy] 生成新状态，避免并发修改。
 */
data class AgentState(
    val plan: List<String> = emptyList(),
    val completedPlan: List<String> = emptyList(),
    val observations: List<Observation> = emptyList(),
    /** 与 [observations] 一一对应的媒体状态，用于压缩旧观测时保留播放状态。 */
    val observationMediaStates: List<MediaState?> = emptyList(),
    val observationSummary: String? = null,
    val actionHistory: List<AgentActionRecord> = emptyList(),
    val summaryHistory: List<String> = emptyList(),
    val actionOutcomes: List<AgentOutcome> = emptyList(),
    val errorDescriptions: List<String> = emptyList(),
    val lastAction: AgentActionRecord? = null,
    val importantNotes: List<String> = emptyList(),
    val consecutiveNoChange: Int = 0,
    val consecutiveFailure: Int = 0,
    /** 上一次失败的工具名与错误签名；用于只累计同类连续失败。 */
    val lastFailureSignature: String? = null,
    val step: Int = 0,
    val cancelled: Boolean = false,
    /** 已经拒绝过的危险动作签名，后续不再询问，也不再执行。 */
    val deniedActionSignatures: Set<String> = emptySet(),
    /** 连续 B/C 后要求 Manager 重新规划。 */
    val needsReplan: Boolean = false,
    val planThought: String? = null,
) {
    val currentObservation: Observation?
        get() = observations.lastOrNull()
}

/** 任务执行路径：快路径命中、快路径回退或慢路径。 */
enum class AgentExecutionPath(val wireValue: String) {
    FAST_PATH_HIT("fast_path_hit"),
    FAST_PATH_FALLBACK("fast_path_fallback"),
    SLOW_PATH("slow_path"),
}

/** 单步进度事件，供网页展示。 */
data class AgentProgress(
    val step: Int,
    val thought: String? = null,
    val toolName: String? = null,
    val summary: String? = null,
    val outcome: AgentOutcome? = null,
    val mediaState: MediaState? = null,
    /** 本次任务使用的执行路径；旧调用方不传时为 null。 */
    val path: AgentExecutionPath? = null,
    /** 缓存状态，取值与 [path] 相同，便于网页兼容展示。 */
    val cacheStatus: AgentExecutionPath? = null,
)

/** 与 [AgentProgress] 等价的命名，便于服务端映射协议消息。 */
typealias AgentStep = AgentProgress

/** 任务最终结果。 */
data class AgentResult(
    val success: Boolean,
    val summary: String,
    val errorCode: AgentErrorCode? = null,
    val error: String? = null,
    val steps: List<AgentProgress> = emptyList(),
    val title: String? = null,
    val source: String? = null,
    val episode: Int? = null,
    val playbackState: String? = null,
    /** 本次任务使用的执行路径；旧调用方不传时为 null。 */
    val path: AgentExecutionPath? = null,
    /** 缓存状态，取值与 [path] 相同。 */
    val cacheStatus: AgentExecutionPath? = null,
)

/** Executor 选出的一个工具调用。 */
data class AgentToolCall(
    val name: String,
    val arguments: JsonObject = JsonObject(emptyMap()),
    val thought: String? = null,
    val description: String? = null,
)

/** 工具执行结果；[terminal] 非空时任务立即结束。 */
data class AgentToolResult(
    val toolName: String,
    val success: Boolean,
    val summary: String,
    /** 工具自身已经完成观测时复用，避免重复观测。 */
    val observation: Observation? = null,
    val mediaState: MediaState? = null,
    val terminal: AgentTerminal? = null,
    /** 本次工具产生的起播结果，由 AgentLoop 持有并供 finish 补全摘要。 */
    val playback: PlaybackResult? = null,
)

/** finish / fail 工具的终止语义。 */
sealed interface AgentTerminal {
    data class Finish(
        val success: Boolean,
        val summary: String,
        val title: String? = null,
        val source: String? = null,
        val episode: Int? = null,
        val mediaState: MediaState? = null,
    ) : AgentTerminal

    data class Fail(
        val reason: String,
        val errorCode: AgentErrorCode = AgentErrorCode.TOOL_FAILED,
    ) : AgentTerminal
}

/** 危险操作确认请求。 */
data class AgentConfirmationRequest(
    val id: String,
    val action: String,
    val reason: String,
)

/** 确认结果；超时需要与用户主动拒绝区分，便于网页和审计展示。 */
enum class AgentConfirmationDecision {
    APPROVED,
    DENIED,
    TIMEOUT,
}

/**
 * 确认门。
 *
 * [requestConfirmation] 保留布尔语义，兼容既有调用方；
 * 新代码应使用 [requestDecision] 以区分拒绝和超时。
 */
interface AgentConfirmationGate {
    suspend fun requestConfirmation(request: AgentConfirmationRequest): Boolean

    suspend fun requestDecision(
        request: AgentConfirmationRequest,
    ): AgentConfirmationDecision =
        if (requestConfirmation(request)) {
            AgentConfirmationDecision.APPROVED
        } else {
            AgentConfirmationDecision.DENIED
        }
}

/** 默认拒绝所有危险操作；服务端会替换为真正等待手机确认的实现。 */
object DenyAllConfirmationGate : AgentConfirmationGate {
    override suspend fun requestConfirmation(request: AgentConfirmationRequest): Boolean = false

    override suspend fun requestDecision(
        request: AgentConfirmationRequest,
    ): AgentConfirmationDecision = AgentConfirmationDecision.DENIED
}

/** Agent 需要用户补充信息时推送的问题。 */
data class AgentQuestionRequest(
    val id: String,
    val question: String,
    val defaultValue: String? = null,
)

/** 用户回答结果；超时与不可用分开，便于返回结构化错误。 */
sealed interface AgentAnswer {
    data class Answered(val answer: String) : AgentAnswer

    data object Timeout : AgentAnswer

    data object Unavailable : AgentAnswer
}

/** 提问门；服务端实现为暂停任务并推送到手机或电视。 */
interface AgentQuestionGate {
    suspend fun ask(request: AgentQuestionRequest): AgentAnswer
}

/** 没有可用提问通道时直接返回不可用，不阻塞任务。 */
object UnavailableQuestionGate : AgentQuestionGate {
    override suspend fun ask(request: AgentQuestionRequest): AgentAnswer = AgentAnswer.Unavailable
}

/**
 * 同时请求电视本地确认和手机网页确认。
 *
 * 安全规则：
 * - 电视本地确认是必需条件；没有本地确认层时一律拒绝；
 * - 手机允许不能替代电视确认；
 * - 手机拒绝可以否决电视允许；
 * - 电视拒绝或超时默认拒绝。
 */
class CompositeConfirmationGate(
    private val remote: AgentConfirmationGate,
    private val local: AgentConfirmationGate? = null,
) : AgentConfirmationGate {

    override suspend fun requestConfirmation(request: AgentConfirmationRequest): Boolean =
        requestDecision(request) == AgentConfirmationDecision.APPROVED

    override suspend fun requestDecision(
        request: AgentConfirmationRequest,
    ): AgentConfirmationDecision {
        val localGate = local ?: return AgentConfirmationDecision.DENIED
        return kotlinx.coroutines.coroutineScope {
            val localDeferred = async {
                localGate.requestDecision(request)
            }
            val remoteDeferred = async {
                remote.requestDecision(request)
            }
            val localDecision = localDeferred.await()
            if (localDecision != AgentConfirmationDecision.APPROVED) {
                remoteDeferred.cancel()
                return@coroutineScope localDecision
            }
            // 电视已允许；手机只能补充或否决，不能替代电视。
            val remoteDecision = remoteDeferred.await()
            if (remoteDecision == AgentConfirmationDecision.DENIED) {
                AgentConfirmationDecision.DENIED
            } else {
                AgentConfirmationDecision.APPROVED
            }
        }
    }
}
