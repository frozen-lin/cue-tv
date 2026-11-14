plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(libs.kotlinx.serialization.json)
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    // golden fixture 位于模块根目录而非资源集，显式声明为输入，
    // 否则修改 fixture 后测试会被判定为 UP-TO-DATE。
    inputs.file("fixtures/protocol-contract.json")
}

// 协议字段或消息类型变化后重新生成 golden fixture，供契约测试与 web 测试共用。
tasks.register<JavaExec>("generateProtocolFixture") {
    group = "verification"
    description = "重新生成 fixtures/protocol-contract.json"
    workingDir = projectDir
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.ohmytv.protocol.ProtocolFixtureGeneratorKt")
}
