package com.ohmytv.agent.confirmation

import android.app.Activity
import android.os.Bundle
import android.view.WindowManager
import com.ohmytv.core.agent.AgentConfirmationDecision
import com.ohmytv.core.agent.AgentConfirmationRequest
import com.ohmytv.core.agent.confirmation.ConfirmationStateMachine
import java.util.concurrent.ConcurrentHashMap

/**
 * 无障碍 overlay 不可用时的全屏确认 Activity。
 *
 * 结果通过 [ConfirmationActivity.resolve] 回传给确认门；
 * 返回键、系统销毁都按拒绝处理，保证危险操作默认不执行。
 */
class ConfirmationActivity : Activity() {

    private var requestId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val id = intent.getStringExtra(EXTRA_ID)
        if (id == null) {
            finish()
            return
        }
        requestId = id
        val request = AgentConfirmationRequest(
            id = id,
            action = intent.getStringExtra(EXTRA_ACTION).orEmpty(),
            reason = intent.getStringExtra(EXTRA_REASON).orEmpty(),
        )
        val timeoutMs = intent.getLongExtra(
            EXTRA_TIMEOUT,
            ConfirmationStateMachine.DEFAULT_TIMEOUT_MS,
        )
        val machine = ConfirmationStateMachine(request, timeoutMs)
        attach(id, this)
        setContentView(
            ConfirmationPanelView(this, request, machine) { decision ->
                resolve(id, decision)
            },
        )
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        val id = requestId
        if (id == null) {
            finish()
        } else {
            resolve(id, AgentConfirmationDecision.DENIED)
        }
    }

    override fun onDestroy() {
        requestId?.let { resolve(it, AgentConfirmationDecision.DENIED) }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_ID: String = "confirm_id"
        const val EXTRA_ACTION: String = "confirm_action"
        const val EXTRA_REASON: String = "confirm_reason"
        const val EXTRA_TIMEOUT: String = "confirm_timeout_ms"

        private val pending = ConcurrentHashMap<String, Pending>()

        fun register(id: String, callback: (AgentConfirmationDecision) -> Unit) {
            pending[id] = Pending(callback)
        }

        fun attach(id: String, activity: ConfirmationActivity) {
            pending[id]?.activity = activity
        }

        /** 回传用户选择；没有匹配请求时忽略。 */
        fun resolve(id: String, decision: AgentConfirmationDecision) {
            val entry = pending.remove(id) ?: return
            entry.activity?.let { activity ->
                if (!activity.isFinishing) {
                    activity.finish()
                }
            }
            entry.callback(decision)
        }

        /** 手机端已确认或任务取消时关闭确认 Activity，不再回调。 */
        fun cancel(id: String) {
            pending.remove(id)?.activity?.let { activity ->
                if (!activity.isFinishing) {
                    activity.finish()
                }
            }
        }
    }

    private class Pending(
        val callback: (AgentConfirmationDecision) -> Unit,
        @Volatile var activity: ConfirmationActivity? = null,
    )
}
