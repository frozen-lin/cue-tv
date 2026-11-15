package com.ohmytv.core.pairing

import java.security.SecureRandom
import java.util.Base64

/**
 * 已配对设备的长期凭据。
 *
 * 明文只在配对成功时下发一次，服务端只保存 [hash]；凭据不随连接、进程或时间失效，
 * 唯一失效途径是电视端移除设备或超出设备上限被淘汰。
 */
object DeviceCredential {
    private const val CREDENTIAL_BYTES = 32
    private val encoder: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()

    /** 生成 32 字节安全随机数，并以 Base64URL 无填充形式返回。 */
    fun issue(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(CREDENTIAL_BYTES)
        random.nextBytes(bytes)
        return encoder.encodeToString(bytes)
    }

    /** 计算凭据的 SHA-256 摘要，与服务端落盘的 credentialHash 同一口径。 */
    fun hash(rawCredential: String): String = TokenCrypto.sha256(rawCredential)
}
