// goodTools 原生工程 —— 独立 Gradle 根（零 Flutter 依赖）。
// 策略 A 全量 Kotlin 移植落点；过渡期生产壳（Flutter）在仓库根 android/ 保持完好，
// 阶段 3 用本工程替换完成切换、移除 Flutter 环境。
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
}

rootProject.name = "goodtools-native"

include(":core")
include(":app")
