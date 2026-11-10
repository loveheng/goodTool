// goodTools 原生应用（阶段 2）：Compose UI + 直连 :core。
// AGP 9.x 内置 Kotlin（不另挂 org.jetbrains.kotlin.android）；Compose 由
// buildFeatures.compose 开启，编译器随内置 Kotlin 自动接入。
// 包名/applicationId = com.goodhub.goodtools（与生产壳保号，阶段 3 切换）。

import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 默认凭证从 .env 读取（.gitignore 第 41 行已忽略；模板见 .env.example）。
// 构建期注入 BuildConfig，仓库源码零明文；未配置为空串 → 保持「缺 Key fail-closed」。
// -P 属性可临时覆盖（不落盘），优先级高于 .env；模板里的 KEY="value" 引号在此剥离。
//
// 阶段 3 解耦：从工程根向上搜索（最多 4 层），使 native/ 仍是子目录与
// 「native/ 提升为仓根」两种布局都能命中同一个 .env，切换时不会静默丢默认配置。
fun findEnvFile(start: File): File? {
    var dir: File? = start
    for (i in 0 until 4) {
        if (dir == null) return null
        val candidate = File(dir, ".env")
        if (candidate.isFile) return candidate
        dir = dir.parentFile
    }
    return null
}

val envFile = findEnvFile(rootProject.projectDir)
if (envFile == null) {
    logger.lifecycle("[native] 未找到 .env，默认凭证保持未配置（fail-closed）")
}
val envValues: Map<String, String> = if (envFile != null) {
    envFile.readLines().mapNotNull { line ->
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#") || !trimmed.contains("=")) {
            return@mapNotNull null
        }
        val key = trimmed.substringBefore("=").removePrefix("export ").trim()
        val value = trimmed.substringAfter("=").trim().removeSurrounding("\"").removeSurrounding("'")
        key to value
    }.toMap()
} else {
    emptyMap()
}

// 版本源：native/version.properties（阶段 3 提升为仓根后仍在 rootProject 下，路径不变）。
val versionProps = Properties().apply {
    val f = File(rootProject.projectDir, "version.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}
val appVersionCode = versionProps.getProperty("versionCode")?.toIntOrNull()
    ?: error("native/version.properties 缺失或 versionCode 非法")
val appVersionName = versionProps.getProperty("versionName")?.takeIf { it.isNotBlank() }
    ?: error("native/version.properties 缺失 versionName")

/** 默认配置读取：-P 属性优先，其次仓库根 .env（均不入库）。 */
fun envDefault(property: String, envKey: String): String =
    (project.findProperty(property) as? String) ?: envValues[envKey].orEmpty()

/** BuildConfig 字符串字面量转义（反斜杠与引号）。 */
fun buildConfigLiteral(value: String): String = value.replace("\\", "\\\\").replace("\"", "\\\"")

val amapDefaultKey = envDefault("amapDefaultKey", "AMAP_DEFAULT_KEY")
val qweatherDefaultHost = envDefault("qweatherDefaultHost", "QWEATHER_DEFAULT_HOST")
val qweatherDefaultKey = envDefault("qweatherDefaultKey", "QWEATHER_DEFAULT_KEY")
val qweatherDefaultProjectId = envDefault("qweatherDefaultProjectId", "QWEATHER_DEFAULT_PROJECT_ID")

android {
    namespace = "com.goodhub.goodtools"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.goodhub.goodtools"
        minSdk = 34
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("String", "AMAP_DEFAULT_KEY", "\"${buildConfigLiteral(amapDefaultKey)}\"")
        buildConfigField("String", "QWEATHER_DEFAULT_HOST", "\"${buildConfigLiteral(qweatherDefaultHost)}\"")
        buildConfigField("String", "QWEATHER_DEFAULT_KEY", "\"${buildConfigLiteral(qweatherDefaultKey)}\"")
        buildConfigField(
            "String",
            "QWEATHER_DEFAULT_PROJECT_ID",
            "\"${buildConfigLiteral(qweatherDefaultProjectId)}\"",
        )
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core"))

    // goodhub 本地 Binder 插件 SDK（GoodHubPluginService + IMcpCallback 契约）。
    // 版本与生产壳 android/app/build.gradle.kts 对齐；本机消费路径见根 build.gradle.kts。
    implementation("com.zzh.goodhub.mcp:goodhub-mcp-plugin-core:0.2.0")

    // FusedLocationProviderClient（定位平台源）；版本与生产壳 geolocator 的 GMS
    // 依赖缓存对齐，本机已缓存 21.2.0 及其传递依赖。
    implementation("com.google.android.gms:play-services-location:21.2.0")

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    // :app 端口层 JVM 单测（与 :core 共用 JUnit5 BOM，无设备可跑）。
    testImplementation(platform("org.junit:junit-bom:5.10.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")

    debugImplementation("androidx.compose.ui:ui-tooling")
}

tasks.withType<Test> {
    useJUnitPlatform()
}
