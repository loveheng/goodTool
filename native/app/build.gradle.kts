// goodTools 原生应用（阶段 2）：Compose UI + 直连 :core。
// AGP 9.x 内置 Kotlin（不另挂 org.jetbrains.kotlin.android）；Compose 由
// buildFeatures.compose 开启，编译器随内置 Kotlin 自动接入。
// 包名/applicationId = com.goodhub.goodtools（与生产壳保号，阶段 3 切换）。

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.goodhub.goodtools"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.goodhub.goodtools"
        minSdk = 34
        targetSdk = 36
        versionCode = 38
        versionName = "0.1.4"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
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
