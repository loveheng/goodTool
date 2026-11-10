// goodTools 原生工程根构建脚本（独立 Gradle，零 Flutter 依赖）。
// 模块：
//   :core —— 纯 JVM 内核（MCP 服务端 + 领域网关 + 地理/日历/数学算法），fast 测试
//   :app  —— 阶段 2 原生 Compose 应用（Compose UI + 原生 channel + McpBinderService 直连 :core）
//
// 依赖仓库：google() + mavenCentral()（kotlin-stdlib / JUnit 5 由此解析）。
// 注意：settings.gradle.kts 的 pluginManagement.repositories 只管解析【插件】，
// 依赖解析必须在此声明，否则 ':core:compileClasspath' 报 "no repositories are defined"。
// 插件版本见 settings.gradle.kts。

allprojects {
    repositories {
        google()
        mavenCentral()
        // goodhub 本地 Binder 契约 SDK（goodhub-mcp-sdk）：本机 publishToMavenLocal 走此处；
        // 免认证离线分发件目录可用 -PmcpSdkDist=<dir> 覆盖（默认 sibling 仓 dist/maven-repo，
        // 由 SDK 仓 scripts/dist.sh 产出——升 SDK 版本后须先在 SDK 仓跑一次 dist.sh）。
        mavenLocal()
        maven {
            val dist = findProperty("mcpSdkDist")?.toString()
                ?: rootProject.file("../../goodhub-mcp-sdk/dist/maven-repo").absolutePath
            url = uri(dist)
        }
    }
}
