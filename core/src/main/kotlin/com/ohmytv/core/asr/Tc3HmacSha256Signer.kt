package com.ohmytv.core.asr

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 腾讯云 API 3.0 的 TC3-HMAC-SHA256 签名。
 *
 * 与官方 SDK 流程一致：规范请求固定使用 POST、根路径和空查询串，
 * 签名头只包含 content-type 与 host，最后按「日期/服务/tc3_request」派生签名密钥。
 */
internal object Tc3HmacSha256Signer {
    private const val ALGORITHM = "HmacSHA256"
    private const val SIGNATURE_METHOD = "TC3-HMAC-SHA256"
    private const val SIGNING_TERMINATOR = "tc3_request"
    private const val SIGNED_HEADERS = "content-type;host"

    /** 返回可直接放入 Authorization 请求头的完整签名串。 */
    fun authorization(
        secretId: String,
        secretKey: String,
        service: String,
        timestampSeconds: Long,
        contentType: String,
        host: String,
        payload: ByteArray,
    ): String {
        val date = utcDate(timestampSeconds)
        val credentialScope = "$date/$service/$SIGNING_TERMINATOR"
        val canonicalRequest = buildString {
            append("POST\n/\n\n")
            append("content-type:").append(contentType).append('\n')
            append("host:").append(host).append("\n\n")
            append(SIGNED_HEADERS).append('\n')
            append(sha256Hex(payload))
        }
        val stringToSign = SIGNATURE_METHOD + "\n" +
            timestampSeconds + "\n" +
            credentialScope + "\n" +
            sha256Hex(canonicalRequest.toByteArray(StandardCharsets.UTF_8))

        val secretDate = hmacSha256(("TC3$secretKey").toByteArray(StandardCharsets.UTF_8), date)
        val secretService = hmacSha256(secretDate, service)
        val secretSigning = hmacSha256(secretService, SIGNING_TERMINATOR)
        val signature = toLowerHex(hmacSha256(secretSigning, stringToSign))

        return "$SIGNATURE_METHOD Credential=$secretId/$credentialScope, " +
            "SignedHeaders=$SIGNED_HEADERS, Signature=$signature"
    }

    internal fun sha256Hex(bytes: ByteArray): String =
        toLowerHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    internal fun hmacSha256(key: ByteArray, data: String): ByteArray {
        val mac = Mac.getInstance(ALGORITHM).apply {
            init(SecretKeySpec(key, ALGORITHM))
        }
        return mac.doFinal(data.toByteArray(StandardCharsets.UTF_8))
    }

    private fun utcDate(timestampSeconds: Long): String {
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return format.format(Date(java.util.concurrent.TimeUnit.SECONDS.toMillis(timestampSeconds)))
    }

    private fun toLowerHex(bytes: ByteArray): String =
        bytes.joinToString(separator = "") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
}
