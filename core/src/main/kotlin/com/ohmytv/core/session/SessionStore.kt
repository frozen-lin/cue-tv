package com.ohmytv.core.session

import com.ohmytv.core.pairing.TokenCrypto
import com.ohmytv.core.time.Clock
import java.security.SecureRandom

/** 控制会话默认有效期：24 小时。 */
const val DEFAULT_SESSION_TTL_MILLIS: Long = 24 * 60 * 60 * 1000L

/** 新会话的签发结果。明文令牌只用于下发 HttpOnly Cookie。 */
data class IssuedSession(
    val token: String,
    val expiresAtMillis: Long,
)

sealed interface SessionValidation {
    data class Valid(
        val sessionId: String,
        val expiresAtMillis: Long,
    ) : SessionValidation

    data object Unknown : SessionValidation

    data object Expired : SessionValidation
}

/**
 * 控制会话仓库。
 *
 * 会话令牌与会话 ID 都只保存 SHA-256 摘要，原始令牌只下发给手机浏览器。
 * 服务重启后仓库为空，用户需要重新扫码。
 *
 * 会话不绑定 IP：手机切换网络或 DHCP 换址后仍可用 Cookie 重连。
 */
class SessionStore(
    private val clock: Clock,
    private val ttlMillis: Long = DEFAULT_SESSION_TTL_MILLIS,
    private val random: SecureRandom = SecureRandom(),
) {
    private data class Record(
        val sessionId: String,
        val expiresAtMillis: Long,
    )

    private val sessions = mutableMapOf<String, Record>()

    fun create(): IssuedSession {
        val rawToken = TokenCrypto.newToken(random)
        val sessionId = TokenCrypto.sha256(rawToken)
        val expiresAt = clock.nowMillis() + ttlMillis
        synchronized(sessions) {
            pruneExpiredLocked()
            sessions[sessionId] = Record(
                sessionId = sessionId,
                expiresAtMillis = expiresAt,
            )
        }
        return IssuedSession(token = rawToken, expiresAtMillis = expiresAt)
    }

    fun validate(rawToken: String): SessionValidation {
        if (rawToken.isBlank()) {
            return SessionValidation.Unknown
        }
        val sessionId = TokenCrypto.sha256(rawToken)
        synchronized(sessions) {
            val record = sessions[sessionId] ?: return SessionValidation.Unknown
            if (record.expiresAtMillis <= clock.nowMillis()) {
                sessions.remove(sessionId)
                return SessionValidation.Expired
            }
            return SessionValidation.Valid(
                sessionId = record.sessionId,
                expiresAtMillis = record.expiresAtMillis,
            )
        }
    }

    fun revoke(rawToken: String) {
        if (rawToken.isBlank()) {
            return
        }
        synchronized(sessions) {
            sessions.remove(TokenCrypto.sha256(rawToken))
        }
    }

    fun pruneExpired() {
        synchronized(sessions) {
            pruneExpiredLocked()
        }
    }

    private fun pruneExpiredLocked() {
        val now = clock.nowMillis()
        sessions.entries.removeIf { it.value.expiresAtMillis <= now }
    }
}
