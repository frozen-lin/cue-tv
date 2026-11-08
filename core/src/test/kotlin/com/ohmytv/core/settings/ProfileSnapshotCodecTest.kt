package com.ohmytv.core.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProfileSnapshotCodecTest {

    @Test
    fun `编码解码保留档案与生效 ID`() {
        val snapshot = ProfileSnapshot(
            profiles = listOf(
                StoredLlmProfile(
                    id = "p1",
                    name = "公司 Key",
                    providerId = "deepseek",
                    endpoint = "https://api.deepseek.com",
                    encryptedApiKey = "enc:abc",
                    model = "deepseek-chat",
                ),
                StoredLlmProfile(
                    id = "local",
                    name = "本地",
                    providerId = null,
                    endpoint = "http://127.0.0.1:1234/v1",
                    encryptedApiKey = "",
                    model = "local-model",
                ),
            ),
            activeProfileId = "p1",
        )

        val decoded = ProfileSnapshotCodec.decode(ProfileSnapshotCodec.encode(snapshot))

        assertEquals(snapshot, decoded)
    }

    @Test
    fun `非法 JSON 返回空快照`() {
        assertEquals(ProfileSnapshot(), ProfileSnapshotCodec.decode("{not-json"))
        assertEquals(ProfileSnapshot(), ProfileSnapshotCodec.decode(""))
    }

    @Test
    fun `忽略未知字段`() {
        val decoded = ProfileSnapshotCodec.decode(
            """{"profiles":[],"activeProfileId":null,"futureField":true}""",
        )

        assertTrue(decoded.profiles.isEmpty())
    }

    @Test
    fun `空快照编码后可以解码`() {
        assertEquals(
            ProfileSnapshot(),
            ProfileSnapshotCodec.decode(ProfileSnapshotCodec.encode(ProfileSnapshot())),
        )
    }
}
