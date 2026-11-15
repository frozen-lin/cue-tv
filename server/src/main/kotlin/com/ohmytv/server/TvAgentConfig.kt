package com.ohmytv.server

import com.ohmytv.core.pairing.DEFAULT_PAIRING_TTL_MILLIS

/** 会话 Cookie 名称，手机网页与 WebSocket 共用。 */
const val DEFAULT_SESSION_COOKIE_NAME: String = "tv_session"

/**
 * 已配对设备 Cookie 的有效期，量级取 10 年。
 *
 * 配对是一次性动作，Cookie 不能用浏览器会话 Cookie：否则关掉浏览器就要重扫。
 * 唯一失效途径是电视端移除设备或超出设备上限被淘汰。
 */
const val PERSISTENT_SESSION_MAX_AGE_SECONDS: Int = 10 * 365 * 24 * 60 * 60

/**
 * TV 端服务器配置。
 */
data class TvAgentConfig(
    val port: Int = 8080,
    val pairingTtlMillis: Long = DEFAULT_PAIRING_TTL_MILLIS,
    /** WebSocket 建立后等待认证消息的时限。 */
    val authTimeoutMillis: Long = 5_000L,
    /**
     * 服务端检查连接心跳的时间粒度，应不大于 [webSocketHeartbeatTimeoutMillis]。
     * 手机网页按同样的节奏发送 [com.ohmytv.protocol.ClientMessage.Ping]。
     */
    val webSocketHeartbeatIntervalMillis: Long = 20_000L,
    /**
     * 多久收不到任何入站帧就判定连接已僵死并关闭。
     *
     * 取 3 个心跳周期：能容忍手机端定时器被浏览器节流一两拍，又不至于让已经断网的连接长期占着连接表。
     * 关闭后由手机端的指数退避重连接管，用户不需要重新扫码。
     */
    val webSocketHeartbeatTimeoutMillis: Long = 60_000L,
    val sessionCookieName: String = DEFAULT_SESSION_COOKIE_NAME,
    /**
     * 激活插件对应的目标包名。
     * 默认空字符串表示未检测到目标应用，运行时由装配层从激活插件注入。
     */
    val targetPackageName: String = "",
    /**
     * 激活插件声明的远程搜索端口。
     * 默认 0 表示未提供远程搜索能力，运行时由装配层从激活插件注入。
     */
    val remoteSearchPort: Int = 0,
    /** 禁止启动的包名黑名单；默认为空表示允许启动任意应用。 */
    val deniedLaunchPackages: Set<String> = emptySet(),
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
    val agentLlmTimeoutMillis: Long = 60_000L,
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
        require(remoteSearchPort == 0 || remoteSearchPort in 1..65535) { "搜索端口必须在 1..65535 之间或为 0" }
        require(pairingTtlMillis > 0) { "配对令牌有效期必须大于 0" }
        require(authTimeoutMillis > 0) { "认证超时时间必须大于 0" }
        require(webSocketHeartbeatIntervalMillis > 0) { "心跳检查间隔必须大于 0" }
        require(webSocketHeartbeatTimeoutMillis > webSocketHeartbeatIntervalMillis) {
            "心跳超时时间必须大于检查间隔"
        }
        require(sessionCookieName.isNotBlank()) { "会话 Cookie 名称不能为空" }
        require(agentMaxSteps > 0) { "Agent 最大步数必须大于 0" }
        require(agentTimeoutMillis > 0) { "Agent 总超时必须大于 0" }
        require(agentLlmTimeoutMillis > 0) { "Agent LLM 超时必须大于 0" }
        require(agentMaxConsecutiveNoChange > 0) { "连续无变化上限必须大于 0" }
        require(agentMaxConsecutiveFailure > 0) { "连续失败上限必须大于 0" }
        require(agentConfirmationTimeoutMillis > 0) { "确认超时必须大于 0" }
        require(agentQuestionTimeoutMillis > 0) { "提问超时必须大于 0" }
    }

    /** 启动应用默认放行，仅拒绝黑名单内的包名。 */
    fun isLaunchAllowed(packageName: String): Boolean = packageName !in deniedLaunchPackages
}
