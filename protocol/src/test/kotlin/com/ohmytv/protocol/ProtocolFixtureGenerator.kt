package com.ohmytv.protocol

import java.io.File

/**
 * 重新生成 protocol/fixtures/protocol-contract.json。
 *
 * 由 Gradle 任务 `generateProtocolFixture` 调用；协议字段或消息类型变化后执行一次，
 * 并连同改动一起提交 fixture，避免契约测试在他人机器上失败。
 */
fun main() {
    val target = File(PROTOCOL_FIXTURE_PATH)
    target.parentFile.mkdirs()
    target.writeText(encodeFixturePretty(buildProtocolFixture()) + "\n")
    println("已写入 ${target.absolutePath}")
}
