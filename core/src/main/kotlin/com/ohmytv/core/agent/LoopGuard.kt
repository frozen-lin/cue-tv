package com.ohmytv.core.agent

/**
 * 每轮循环开头的前置守卫：取消、总超时、步数与连续失败/无变化上限。
 *
 * 返回 null 表示可以继续；返回结果表示任务应立即终止。
 * 集中在此避免主循环被上限判断淹没。
 */
internal class LoopGuard(private val context: AgentExecutionContext) {

    suspend fun check(): AgentResult? {
        if (context.cancellationRequested()) {
            return context.cancelled()
        }
        if (context.clock.nowMillis() >= context.deadline) {
            return context.failure(AgentErrorCode.TOTAL_TIMEOUT, "任务执行超时")
        }
        if (context.state.step >= context.limits.maxSteps) {
            return context.failure(AgentErrorCode.STEP_LIMIT, "任务已达到最大步数")
        }
        if (context.state.consecutiveNoChange >= context.limits.maxConsecutiveNoChange) {
            return context.failure(AgentErrorCode.NO_PROGRESS, "连续多次界面没有变化，任务已停止")
        }
        if (context.state.consecutiveFailure >= context.limits.maxConsecutiveFailure) {
            return context.failure(AgentErrorCode.REPEATED_FAILURE, "连续多次动作失败，任务已停止")
        }
        return null
    }
}
