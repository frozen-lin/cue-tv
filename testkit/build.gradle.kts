plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":core"))
    api(project(":protocol"))
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.test)

    testImplementation(libs.junit5)
}

tasks.test {
    useJUnitPlatform()
}
