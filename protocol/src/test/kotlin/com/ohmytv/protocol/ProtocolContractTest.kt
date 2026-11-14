package com.ohmytv.protocol

import java.io.File
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 协议契约测试：保证 sealed 消息子类、@SerialName 与 golden fixture 一致。
 *
 * fixture 由 `generateProtocolFixture` 生成，web 测试读取同一份文件校验 TS 联合类型的 type 字面量，
 * 从而把「Kotlin @SerialName 与 TS type 字面量一一对应」的校验收敛到一处。
 */
class ProtocolContractTest {

    @Test
    fun `客户端消息覆盖全部 sealed 子类`() {
        assertSubclassesCovered(
            sealedSubclassesOf(ClientMessage::class.java),
            clientMessageSamples,
        )
    }

    @Test
    fun `服务端消息覆盖全部 sealed 子类`() {
        assertSubclassesCovered(
            sealedSubclassesOf(ServerMessage::class.java),
            serverMessageSamples,
        )
    }

    @Test
    fun `代表实例编码后可解码回原值且带正确 type`() {
        clientMessageSamples.forEach { (klass, sample) ->
            assertRoundTrip(klass, sample, ::encodeClientSample, ::decodeClientSample)
        }
        serverMessageSamples.forEach { (klass, sample) ->
            assertRoundTrip(klass, sample, ::encodeServerSample, ::decodeServerSample)
        }
    }

    @Test
    fun `golden fixture 与当前协议一致`() {
        val fixtureFile = File(PROTOCOL_FIXTURE_PATH)
        assertTrue(
            fixtureFile.isFile,
            "缺少 golden fixture $PROTOCOL_FIXTURE_PATH，请运行 ./gradlew :protocol:generateProtocolFixture",
        )
        val expected = ProtocolJson.parseToJsonElement(fixtureFile.readText())
        assertEquals(
            expected,
            buildProtocolFixture(),
            "golden fixture 已过期，请运行 ./gradlew :protocol:generateProtocolFixture",
        )
    }

    private fun <T : Any> assertSubclassesCovered(
        subclasses: List<KClass<out T>>,
        samples: Map<KClass<out T>, T>,
    ) {
        assertEquals(
            subclasses.toSet(),
            samples.keys,
            "sealed 子类与契约样本不一致；新增消息类型时需补充样本并重新生成 fixture",
        )
        subclasses.forEach { klass ->
            assertTrue(klass.protocolSerialName().isNotEmpty())
        }
    }

    private fun <T : Any> assertRoundTrip(
        klass: KClass<out T>,
        sample: T,
        encode: (T) -> String,
        decode: (String) -> T,
    ) {
        val raw = encode(sample)
        assertTrue(raw.contains("\"type\":\"${klass.protocolSerialName()}\""))
        assertEquals(sample, decode(raw))
    }
}
