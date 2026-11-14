plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    jacoco
}

android {
    namespace = "com.ohmytv.agent"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ohmytv.agent"
        minSdk = 26
        targetSdk = 29
        versionCode = 1
        versionName = "0.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
    }

    packaging {
        resources.excludes += setOf(
            "/META-INF/AL2.0",
            "/META-INF/LGPL2.1",
            "/META-INF/INDEX.LIST",
        )
    }

    testOptions {
        unitTests.all {
            it.extensions.configure(
                org.gradle.testing.jacoco.plugins.JacocoTaskExtension::class.java,
            ) {
                isIncludeNoLocationClasses = true
                excludes = listOf("jdk.internal.*")
            }
        }
    }
}

tasks.register<org.gradle.testing.jacoco.tasks.JacocoReport>("jacocoTestReport") {
    dependsOn("testDebugUnitTest")
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
    val excludes = listOf(
        "**/R.class",
        "**/R$*.class",
        "**/BuildConfig.*",
        // Activity、Service、Receiver 与确认 UI 属于 Android 胶水层，不计入 JVM 逻辑覆盖率。
        // 使用不带点的通配符，确保同时排除 Kotlin 生成的 $Companion、lambda 等内部类。
        "**/MainActivity*",
        "**/SettingsActivity*",
        "**/confirmation/ConfirmationActivity*",
        "**/confirmation/ConfirmationPanelView*",
        "**/confirmation/AccessibilityOverlayConfirmationUi*",
        "**/confirmation/FallbackConfirmationUi*",
        "**/confirmation/AndroidTvConfirmationUi*",
        "**/TvAgentService*",
        "**/BootCompletedReceiver*",
        "**/accessibility/TvAccessibilityService*",
        // 装配根只做 wiring，依赖 Context/PackageManager/系统服务，属于胶水层。
        "**/TvAgentRuntime*",
    )
    classDirectories.setFrom(
        files(
            fileTree(layout.buildDirectory.dir("tmp/kotlin-classes/debug")) {
                exclude(excludes)
            },
            fileTree(layout.buildDirectory.dir("intermediates/javac/debug/classes")) {
                exclude(excludes)
            },
        ),
    )
    sourceDirectories.setFrom(files("src/main/kotlin", "src/main/java"))
    executionData.setFrom(
        fileTree(layout.buildDirectory) {
            include("jacoco/testDebugUnitTest.exec")
        },
    )
}

// 把手机 App 的 APK 内置到 TV 应用 assets，供网页「下载手机 App」入口使用。
// APK 是构建产物，已被 .gitignore 的 *.apk 规则排除。
val copyPhoneAppApk by tasks.registering(Copy::class) {
    dependsOn(":phoneapp:assembleDebug")
    from(rootProject.layout.projectDirectory.dir("phoneapp/build/outputs/apk/debug/phoneapp-debug.apk"))
    into(layout.projectDirectory.dir("src/main/assets"))
    rename { "phoneapp.apk" }
}

tasks.named("preBuild") { dependsOn(copyPhoneAppApk) }

dependencies {
    implementation(project(":protocol"))
    implementation(project(":core"))
    implementation(project(":server"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)

    testImplementation(kotlin("test"))
    testImplementation(libs.junit4)
    testImplementation(project(":testkit"))
}
