// goodTools 原生工程 Gradle 根（阶段 3 切换后 = 仓根，零 Flutter 依赖）。
// 策略 A 全量 Kotlin 移植落点；

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.4.0" apply false
    id("com.android.application") version "9.1.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.0" apply false
    // Baseline Profiles 工具链：androidx.baselineprofile 插件与 androidx.benchmark
    // 同版本发布（1.5.0 = 2026-09 稳定版，官方推荐链 AGP 8.0+/macro 1.5.0/installer 1.4.1）。
    id("androidx.baselineprofile") version "1.5.0" apply false
}

rootProject.name = "goodtools-native"

include(":core")
include(":app")
include(":baselineprofile")
