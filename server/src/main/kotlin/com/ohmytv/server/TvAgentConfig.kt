package com.ohmytv.server

import com.ohmytv.core.pairing.DEFAULT_PAIRING_TTL_MILLIS
import com.ohmytv.core.session.DEFAULT_SESSION_TTL_MILLIS

/** 会话 Cookie 名称，手机网页与 WebSocket 共用。 */
const val DEFAULT_SESSION_COOKIE_NAME: String = "tv_session"

/**
 * TV 端服务器配置。
 */
data class TvAgentConfig(
    val port: Int = 8080,
    val pairingTtlMillis: Long = DEFAULT_PAIRING_TTL_MILLIS,
    val sessionTtlMillis: Long = DEFAULT_SESSION_TTL_MILLIS,
    /** WebSocket 建立后等待认证消息的时限。 */
    val authTimeoutMillis: Long = 5_000L,
    val sessionCookieName: String = DEFAULT_SESSION_COOKIE_NAME,
    /** 影视仓包名。Phase 0 已确认；工单 11 会改为运行时发现。 */
    val targetPackageName: String = "com.huawei.himovceie",
    /** 影视仓远程搜索服务端口。 */
    val remoteSearchPort: Int = 9978,
    /** 额外允许启动的包名，例如调试用的假影视仓。 */
    val extraAllowedLaunchPackages: Set<String> = emptySet(),
    /**
     * 受保护的本应用包名。设备自动化通道拒绝观测和操作该应用的界面，
     * 避免手机或 Agent 修改设置页里的 LLM 配置。
     */
    val protectedPackageName: String? = null,
    /**
     * 快进能力真机验证结果。
     * null 表示尚未验证，网页会明确标记为“待后续验证”。
     */
    val fastForwardSupported: Boolean? = null,
    val agentMaxSteps: Int = 30,
    val agentTimeoutMillis: Long = 300_000L,
    val agentLlmTimeoutMillis: Long = 30_000L,
    val agentMaxConsecutiveNoChange: Int = 3,
    val agentMaxConsecutiveFailure: Int = 3,
    val agentConfirmationTimeoutMillis: Long = 15_000L,
    /** Agent 等待用户回答提问的时限；超时返回结构化错误。 */
    val agentQuestionTimeoutMillis: Long = 120_000L,
    val agentPlannerEnabled: Boolean = true,
    val agentNotetakerEnabled: Boolean = false,
    /** 成功路径缓存开关；默认开启，测试可通过注入空实现关闭。 */
    val cacheEnabled: Boolean = true,
) {
    init {
        require(port in 1..65535) { "端口必须在 1..65535 之间" }
        require(remoteSearchPort in 1..65535) { "搜索端口必须在 1..65535 之间" }
        require(pairingTtlMillis > 0) { "配对令牌有效期必须大于 0" }
        require(sessionTtlMillis > 0) { "会话有效期必须大于 0" }
        require(authTimeoutMillis > 0) { "认证超时时间必须大于 0" }
        require(sessionCookieName.isNotBlank()) { "会话 Cookie 名称不能为空" }
        require(targetPackageName.isNotBlank()) { "目标包名不能为空" }
        require(agentMaxSteps > 0) { "Agent 最大步数必须大于 0" }
        require(agentTimeoutMillis > 0) { "Agent 总超时必须大于 0" }
        require(agentLlmTimeoutMillis > 0) { "Agent LLM 超时必须大于 0" }
        require(agentMaxConsecutiveNoChange > 0) { "连续无变化上限必须大于 0" }
        require(agentMaxConsecutiveFailure > 0) { "连续失败上限必须大于 0" }
        require(agentConfirmationTimeoutMillis > 0) { "确认超时必须大于 0" }
        require(agentQuestionTimeoutMillis > 0) { "提问超时必须大于 0" }
    }

    /** 启动应用只允许目标包和显式白名单，避免变成任意应用启动器。 */
    fun isLaunchAllowed(packageName: String): Boolean =
        packageName == targetPackageName || packageName in extraAllowedLaunchPackages
}
