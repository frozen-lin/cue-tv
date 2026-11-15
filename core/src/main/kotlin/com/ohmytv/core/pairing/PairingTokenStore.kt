package com.ohmytv.core.pairing

import com.ohmytv.core.time.Clock
import java.security.SecureRandom

/** 配对令牌默认有效期：10 分钟。 */
const val DEFAULT_PAIRING_TTL_MILLIS: Long = 10 * 60 * 1000L

/** 签发结果。明文令牌只在这里返回一次，调用方不应持久化。 */
data class IssuedPairingToken(
    val token: String,
    val expiresAtMillis: Long,
)

enum class PairingFailure {
    UNKNOWN_TOKEN,
    EXPIRED,
    ALREADY_USED,
    IP_MISMATCH,
}

sealed interface PairingResult {
    data class Success(val expiresAtMillis: Long) : PairingResult

    data class Failure(val reason: PairingFailure) : PairingResult
}

/**
 * 一次性配对令牌仓库。
 *
 * - 令牌使用 32 字节安全随机数，仓库只保存 SHA-256 摘要。
 * - 默认 10 分钟后过期，使用注入的 [Clock]，便于测试。
 * - 首次兑换成功时绑定来源 IP，且令牌只能使用一次。
 */
class PairingTokenStore(
    private val clock: Clock,
    private val ttlMillis: Long = DEFAULT_PAIRING_TTL_MILLIS,
    private val random: SecureRandom = SecureRandom(),
) {
    private data class Entry(
        val expiresAtMillis: Long,
        var used: Boolean,
        var boundIp: String?,
    )

    private val entries = mutableMapOf<String, Entry>()

    fun issue(): IssuedPairingToken {
        val rawToken = TokenCrypto.newToken(random)
        val expiresAt = clock.nowMillis() + ttlMillis
        synchronized(entries) {
            pruneExpiredLocked()
            entries[TokenCrypto.sha256(rawToken)] = Entry(
                expiresAtMillis = expiresAt,
                used = false,
                boundIp = null,
            )
        }
        return IssuedPairingToken(token = rawToken, expiresAtMillis = expiresAt)
    }

    /**
     * 只校验令牌是否仍可用，不消费也不绑定来源 IP。
     *
     * 两阶段配对的第一步（渲染配对页）用它判断二维码是否还有效；
     * 真正的兑换仍走 [redeem]，一次性语义不变。
     */
    fun inspect(rawToken: String): PairingResult = synchronized(entries) {
        when (val check = checkLocked(rawToken)) {
            is TokenCheck.Usable -> PairingResult.Success(check.entry.expiresAtMillis)
            is TokenCheck.Rejected -> PairingResult.Failure(check.reason)
        }
    }

    fun redeem(rawToken: String, clientIp: String): PairingResult = synchronized(entries) {
        // 过期与已用校验和 inspect 共用一处，避免两条路径的判定漂移。
        val entry = when (val check = checkLocked(rawToken)) {
            is TokenCheck.Usable -> check.entry
            is TokenCheck.Rejected -> return@synchronized PairingResult.Failure(check.reason)
        }
        // 单次使用语义下 boundIp 只会在 used=true 后存在；
        // 此分支保留给后续多阶段配对，当前不可达。
        val boundIp = entry.boundIp
        if (boundIp != null && boundIp != clientIp) {
            return@synchronized PairingResult.Failure(PairingFailure.IP_MISMATCH)
        }

        entry.used = true
        entry.boundIp = clientIp
        PairingResult.Success(entry.expiresAtMillis)
    }

    private sealed interface TokenCheck {
        data class Usable(val entry: Entry) : TokenCheck

        data class Rejected(val reason: PairingFailure) : TokenCheck
    }

    /** 令牌可用性判定：空白、未知、过期与已用都在这里，inspect 与 redeem 共用。 */
    private fun checkLocked(rawToken: String): TokenCheck {
        if (rawToken.isBlank()) {
            return TokenCheck.Rejected(PairingFailure.UNKNOWN_TOKEN)
        }
        val key = TokenCrypto.sha256(rawToken)
        val entry = entries[key] ?: return TokenCheck.Rejected(PairingFailure.UNKNOWN_TOKEN)
        if (entry.expiresAtMillis <= clock.nowMillis()) {
            entries.remove(key)
            return TokenCheck.Rejected(PairingFailure.EXPIRED)
        }
        // 先拒绝已使用令牌，避免从其它 IP 重放时泄露该令牌的绑定状态。
        if (entry.used) {
            return TokenCheck.Rejected(PairingFailure.ALREADY_USED)
        }
        return TokenCheck.Usable(entry)
    }

    private fun pruneExpiredLocked() {
        val now = clock.nowMillis()
        entries.entries.removeIf { it.value.expiresAtMillis <= now }
    }
}
