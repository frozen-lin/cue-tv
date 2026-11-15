package com.ohmytv.agent

import com.ohmytv.core.status.KeepAliveMode
import com.ohmytv.core.status.KeepAliveStrategy

/**
 * 默认保活策略：进入画中画保持进程可见。
 *
 * 实际的进入与退出判断收敛在 [PipFullscreenPolicy]，由 `MainActivity` 在生命周期回调中执行；
 * 这里只声明模式，供状态快照上报。
 */
object PipKeepAliveStrategy : KeepAliveStrategy {
    override fun mode(): KeepAliveMode = KeepAliveMode.PIP
}
