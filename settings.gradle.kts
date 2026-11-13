pluginManagement {
    repositories {
        // 本机网络无法直连 Google Maven，优先使用阿里云镜像。
        maven("https://maven.aliyun.com/repository/google")
        maven("https://maven.aliyun.com/repository/gradle-plugin")
        maven("https://maven.aliyun.com/repository/central")
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven("https://maven.aliyun.com/repository/google")
        maven("https://maven.aliyun.com/repository/central")
        google()
        mavenCentral()
    }
}

rootProject.name = "oh-my-tv-agent"

include(":protocol")
include(":core")
include(":server")
include(":testkit")
include(":app")
include(":mockapp")
include(":phoneapp")
