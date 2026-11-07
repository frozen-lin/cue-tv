package com.ohmytv.core.pairing

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * 令牌生成与摘要工具。
 *
 * 只暴露随机令牌和 SHA-256 摘要，配对令牌与会话令牌的明文都不会落盘或写入日志。
 */
internal object TokenCrypto {
    private const val TOKEN_BYTES = 32
    private val encoder: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()

    /** 生成 32 字节安全随机数，并以 Base64URL 无填充形式返回。 */
    fun newToken(random: SecureRandom): String {
        val bytes = ByteArray(TOKEN_BYTES)
        random.nextBytes(bytes)
        return encoder.encodeToString(bytes)
    }

    /** 计算令牌的 SHA-256 摘要，服务端只保存该摘要。 */
    fun sha256(rawToken: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(rawToken.toByteArray(Charsets.UTF_8))
        return encoder.encodeToString(digest)
    }
}
