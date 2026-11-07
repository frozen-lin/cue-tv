package com.ohmytv.agent.confirmation

import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationRequest

/** 确认层当前焦点。默认必须在“拒绝”。 */
enum class ConfirmationFocus {
    DENY,
    APPROVE,
}

/** 遥控器按键抽象，便于 JVM 测试。 */
enum class ConfirmationKey {
    LEFT,
    RIGHT,
    UP,
    DOWN,
    ENTER,
    BACK,
}

/**
 * 危险操作确认状态机。
 *
 * 默认焦点在“拒绝”；方向键切换焦点，确认键执行当前焦点，
 * 返回键始终拒绝；超时由 [TvConfirmationGate] 调用 [onTimeout]。
 * 一旦产生结果，后续按键不再改变结果。
 */
class ConfirmationStateMachine(
    val request: AgentConfirmationRequest,
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) {
    var focus: ConfirmationFocus = ConfirmationFocus.DENY
        private set

    var decision: AgentConfirmationDecision? = null
        private set

    val isFinished: Boolean
        get() = decision != null

    fun onKey(key: ConfirmationKey): AgentConfirmationDecision? {
        decision?.let { return it }
        when (key) {
            ConfirmationKey.LEFT,
            ConfirmationKey.RIGHT,
            ConfirmationKey.UP,
            ConfirmationKey.DOWN,
            -> toggleFocus()

            ConfirmationKey.ENTER -> {
                if (focus == ConfirmationFocus.DENY) {
                    deny()
                } else {
                    approve()
                }
            }

            ConfirmationKey.BACK -> deny()
        }
        return decision
    }

    fun approve(): AgentConfirmationDecision = finish(AgentConfirmationDecision.APPROVED)

    fun deny(): AgentConfirmationDecision = finish(AgentConfirmationDecision.DENIED)

    fun onTimeout(): AgentConfirmationDecision = finish(AgentConfirmationDecision.TIMEOUT)

    private fun toggleFocus() {
        focus = if (focus == ConfirmationFocus.DENY) {
            ConfirmationFocus.APPROVE
        } else {
            ConfirmationFocus.DENY
        }
    }

    private fun finish(value: AgentConfirmationDecision): AgentConfirmationDecision {
        if (decision == null) {
            decision = value
        }
        return decision ?: value
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS: Long = 15_000L
    }
}
