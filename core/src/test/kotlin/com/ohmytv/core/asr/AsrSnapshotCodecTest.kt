package com.ohmytv.core.asr

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AsrSnapshotCodecTest {

    @Test
    fun `快照可编码并解码`() {
        val snapshot = AsrSnapshot(
            StoredAsrConfig(
                provider = "tencent",
                encryptedSecretId = "enc-id",
                encryptedSecretKey = "enc-key",
            ),
        )

        val decoded = AsrSnapshotCodec.decode(AsrSnapshotCodec.encode(snapshot))

        assertEquals(snapshot, decoded)
    }

    @Test
    fun `损坏数据按空快照处理`() {
        assertEquals(AsrSnapshot(), AsrSnapshotCodec.decode("not-json"))
        assertNull(AsrSnapshotCodec.decodeOrNull("not-json"))
    }

    @Test
    fun `旧版缺少 config 字段时按未配置处理`() {
        val decoded = AsrSnapshotCodec.decode("{}")

        assertEquals(AsrSnapshot(), decoded)
    }
}
