import java.io.IOException

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    jacoco
}

/*
 * 前端构建接入：
 * - processResources 依赖 web/ 的 npm ci 与 npm run build，Vite 产物直接写入
 *   server/src/main/resources/web，随 APK 资源一起进入 classpath。
 * - 构建机没有 Node.js 时会给出明确错误；如果已有构建产物，可用
 *   ./gradlew ... -PskipWebBuild=true 跳过前端构建。
 */
val webProjectDir = rootProject.layout.projectDirectory.dir("web")
val skipWebBuild = providers.gradleProperty("skipWebBuild")
    .map { it.toBooleanStrictOrNull() ?: false }
    .getOrElse(false)
val npmExecutable = if (System.getProperty("os.name").lowercase().contains("windows")) {
    "npm.cmd"
} else {
    "npm"
}

val checkNpm by tasks.registering {
    doLast {
        try {
            val process = ProcessBuilder(npmExecutable, "--version")
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
            if (process.waitFor() != 0) {
                throw GradleException("npm 不可用，输出：$output")
            }
        } catch (error: IOException) {
            throw GradleException(
                "未找到 Node.js/npm，无法构建前端。请安装 Node.js 20+，" +
                    "或使用 -PskipWebBuild=true 跳过构建（需已有 web 构建产物）。",
                error,
            )
        }
    }
}

val webInstall by tasks.registering(Exec::class) {
    dependsOn(checkNpm)
    workingDir = webProjectDir.asFile
    commandLine(npmExecutable, "ci")
    inputs.files(
        webProjectDir.file("package.json"),
        webProjectDir.file("package-lock.json"),
    )
    outputs.dir(webProjectDir.dir("node_modules"))
}

val webBuild by tasks.registering(Exec::class) {
    dependsOn(webInstall)
    workingDir = webProjectDir.asFile
    commandLine(npmExecutable, "run", "build")
    inputs.dir(webProjectDir.dir("src"))
    inputs.files(
        webProjectDir.file("index.html"),
        webProjectDir.file("package.json"),
        webProjectDir.file("package-lock.json"),
        webProjectDir.file("tsconfig.json"),
        webProjectDir.file("vite.config.ts"),
    )
    outputs.dir(layout.projectDirectory.dir("src/main/resources/web"))
}

tasks.named("processResources") {
    if (!skipWebBuild) {
        dependsOn(webBuild)
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":protocol"))
    api(project(":core"))

    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.websockets)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(project(":testkit"))
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.core)
    testImplementation(libs.ktor.client.cio)
    testImplementation(libs.ktor.client.websockets)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(kotlin("test"))
    testRuntimeOnly(libs.logback.classic)
}

tasks.test {
    useJUnitPlatform()
}

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}
