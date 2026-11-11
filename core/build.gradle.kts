plugins {
    id("org.jetbrains.kotlin.jvm")
}

description = "goodTools 内核（纯 JVM）：策略 A 全量 Kotlin 移植落点，零 Android/Flutter 依赖，fast 测试。"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // 农历/节气引擎：6tail 官方 Java 移植（与仓内 Dart 包 package:lunar 1.7.8 同作者同版本，
    // 算法等价有保证；MIT、零传递依赖、纯 JVM）。用户 2026-11-10 拍板引入，替代手翻
    // ShouXingUtil ~5000 行天文算法（最高险点降为封装层 + 测试钉死行为）。
    implementation("cn.6tail:lunar:1.7.8")

    // JSON 编解码（模块 #7 MCP 内核：JSON-RPC 消息面必需；Apache-2.0、零传递依赖、
    // 纯 JVM）。parse 走 JsonParser + 归一转换（数字→Long/Double，对象→LinkedHashMap
    // 保序）；encode 保留 null 值、禁 HTML 转义，对齐 Dart jsonEncode 行为。
    implementation("com.google.code.gson:gson:2.11.0")

    // HTTP 调试通道传输层零依赖：内嵌 server 为自研 mini HTTP（java.net BIO），
    // 第三方内嵌 server 三连败（JDK HttpServer / NanoHTTPD / smart-http 均
    // Android 不可用或违反仅绑回环拍板），2026-11-10 定版自研，不再引库。


    // JUnit 5：BOM 是 org.junit:junit-bom（非 junit-jupiter 聚合库）；
    // junit-jupiter 聚合 api+params+engine，版本由 BOM 管理。
    testImplementation(platform("org.junit:junit-bom:5.10.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test> {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
    }
}
