package com.ohmytv.server

import com.ohmytv.core.pairing.PairingFailure
import com.ohmytv.core.pairing.PairingResult
import com.ohmytv.core.pairing.PairingTokenStore
import com.ohmytv.testkit.FakeClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PairingTokenStoreTest {
    private val clock = FakeClock()
    private val store = PairingTokenStore(clock)

    @Test
    fun `令牌为 32 字节随机数的 Base64URL 无填充编码`() {
        val token = store.issue().token

        assertTrue(Regex("^[A-Za-z0-9_-]{43}$").matches(token), "实际令牌长度 ${token.length}")
    }

    @Test
    fun `有效令牌可以兑换一次并绑定首次使用的 IP`() {
        val issued = store.issue()

        val first = store.redeem(issued.token, "192.168.1.20")

        val success = assertIs<PairingResult.Success>(first)
        assertEquals(issued.expiresAtMillis, success.expiresAtMillis)
    }

    @Test
    fun `同一 IP 重复使用令牌会被拒绝`() {
        val issued = store.issue()
        store.redeem(issued.token, "192.168.1.20")

        val second = store.redeem(issued.token, "192.168.1.20")

        val failure = assertIs<PairingResult.Failure>(second)
        assertEquals(PairingFailure.ALREADY_USED, failure.reason)
    }

    @Test
    fun `已用令牌从不同 IP 重放只返回已使用`() {
        val issued = store.issue()
        store.redeem(issued.token, "192.168.1.20")

        val second = store.redeem(issued.token, "192.168.1.21")

        val failure = assertIs<PairingResult.Failure>(second)
        assertEquals(PairingFailure.ALREADY_USED, failure.reason)
    }

    @Test
    fun `超过十分钟的令牌会被拒绝`() {
        val issued = store.issue()
        clock.advanceBy(10 * 60 * 1000L + 1L)

        val result = store.redeem(issued.token, "192.168.1.20")

        val failure = assertIs<PairingResult.Failure>(result)
        assertEquals(PairingFailure.EXPIRED, failure.reason)
    }

    @Test
    fun `未知令牌会被拒绝`() {
        val result = store.redeem("not-a-real-token", "192.168.1.20")

        val failure = assertIs<PairingResult.Failure>(result)
        assertEquals(PairingFailure.UNKNOWN_TOKEN, failure.reason)
    }

    @Test
    fun `预检令牌不消费令牌且不绑定来源 IP`() {
        val issued = store.issue()

        assertIs<PairingResult.Success>(store.inspect(issued.token))
        assertIs<PairingResult.Success>(store.inspect(issued.token))

        // 预检之后仍可从任意 IP 完成一次性兑换。
        assertIs<PairingResult.Success>(store.redeem(issued.token, "192.168.1.30"))
        val failure = assertIs<PairingResult.Failure>(store.inspect(issued.token))
        assertEquals(PairingFailure.ALREADY_USED, failure.reason)
    }

    @Test
    fun `预检会拒绝过期与未知的令牌`() {
        val issued = store.issue()
        clock.advanceBy(10 * 60 * 1000L + 1L)

        assertEquals(PairingFailure.EXPIRED, assertIs<PairingResult.Failure>(store.inspect(issued.token)).reason)
        assertEquals(
            PairingFailure.UNKNOWN_TOKEN,
            assertIs<PairingResult.Failure>(store.inspect("not-a-real-token")).reason,
        )
    }

    @Test
    fun `空白令牌会被拒绝且不会抛异常`() {
        val result = store.redeem("", "192.168.1.20")

        val failure = assertIs<PairingResult.Failure>(result)
        assertEquals(PairingFailure.UNKNOWN_TOKEN, failure.reason)
    }
}
