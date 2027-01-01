// goodTools 原生应用（阶段 2）：Compose UI + 直连 :core。
// AGP 9.x 内置 Kotlin（不另挂 org.jetbrains.kotlin.android）；Compose 由
// buildFeatures.compose 开启，编译器随内置 Kotlin 自动接入。
// 包名/applicationId = com.goodhub.goodtools（与生产壳保号，阶段 3 切换）。

import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    // Baseline Profiles 链路（2027-01-01 启动优化轮 C1 裁决放行）：R2 自更新 sideload
    // 无 Play Cloud Profiles 兜底，profile 必须打进 APK——本插件接管生成产物源集与
    // release 打包（R8 重建混淆映射，isMinifyEnabled=true 兼容，AGP 8.0+）。
    id("androidx.baselineprofile")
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
// 3dmap 版本可覆盖（模拟器轮次换低版本 aar：-Pamap3dmapVersion=10.0.600）；
// 默认 11.3.300 = 16KB 页适配版（真机基线），低版本仅用于模拟器调试。
val amap3dmapVersion = (project.findProperty("amap3dmapVersion") as? String) ?: "11.3.300"
val amapNativeKey = envDefault("amapNativeKey", "AMAP_NATIVE_KEY")
val qweatherDefaultHost = envDefault("qweatherDefaultHost", "QWEATHER_DEFAULT_HOST")
val qweatherDefaultKey = envDefault("qweatherDefaultKey", "QWEATHER_DEFAULT_KEY")
val qweatherDefaultProjectId = envDefault("qweatherDefaultProjectId", "QWEATHER_DEFAULT_PROJECT_ID")
val updateSourceUrl = envDefault("updateSourceUrl", "UPDATE_SOURCE_URL")

// release 签名（前置待办：正式发布前配自有签名）。凭据全部经仓库根 .env 注入，
// 禁入仓禁入日志。RELEASE_STORE_FILE 为空 = 未配置，release 维持 unsigned（仍可构建）。
val releaseStoreFile = envDefault("releaseStoreFile", "RELEASE_STORE_FILE")
val releaseStorePassword = envDefault("releaseStorePassword", "RELEASE_STORE_PASSWORD")
val releaseKeyAlias = envDefault("releaseKeyAlias", "RELEASE_KEY_ALIAS")
val releaseKeyPassword = envDefault("releaseKeyPassword", "RELEASE_KEY_PASSWORD")

android {
    namespace = "com.goodhub.goodtools"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.goodhub.goodtools"
        minSdk = 34
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        manifestPlaceholders["AMAP_NATIVE_KEY"] = amapNativeKey
        buildConfigField("String", "AMAP_DEFAULT_KEY", "\"${buildConfigLiteral(amapDefaultKey)}\"")
        buildConfigField("String", "QWEATHER_DEFAULT_HOST", "\"${buildConfigLiteral(qweatherDefaultHost)}\"")
        buildConfigField("String", "QWEATHER_DEFAULT_KEY", "\"${buildConfigLiteral(qweatherDefaultKey)}\"")
        buildConfigField(
            "String",
            "QWEATHER_DEFAULT_PROJECT_ID",
            "\"${buildConfigLiteral(qweatherDefaultProjectId)}\"",
        )
        // R2 自更新默认源（编译期注入；空串 = 未配置，更新检查 fail-closed 出提示）。
        buildConfigField("String", "UPDATE_SOURCE_URL", "\"${buildConfigLiteral(updateSourceUrl)}\"")
    }

    signingConfigs {
        if (releaseStoreFile.isNotBlank()) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            // S0-1：Release 是唯一发布质量代表。SDK AAR 与高德 AAR 实测均无 consumer
            // rules，keep 规则由 app/proguard-rules.pro 显式配死；资源缩减暂不开启，
            // 待 G0 真机门通过后按实际反射面收窄规则再评估（不静默放行）。
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (releaseStoreFile.isNotBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // S2-3 稳定性基建：报告由 -PcomposeReports=true 显式开启（默认关闭，不拖慢日常编译）。
    // 产物 = app/build/compose-metrics/{metrics,reports}，机械断言 = compose-stability.sh。
    composeCompiler {
        if (project.findProperty("composeReports") == "true") {
            metricsDestination.set(layout.buildDirectory.dir("compose-metrics/metrics"))
            reportsDestination.set(layout.buildDirectory.dir("compose-metrics/reports"))
        }
        // Kotlin 2.4：Strong Skipping 已默认开启；复数 API 取代已弃用的单文件配置。
        stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
    }

    // Compose-only 工程不依赖 Fragment，ActivityResultLauncher 直接挂 ComponentActivity 时
    // InvalidFragmentVersionForActivityResult 为误报（规则假设存在 < 1.3.0 的 Fragment 依赖）。
    lint {
        disable += "InvalidFragmentVersionForActivityResult"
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
    implementation("com.zzh.goodhub.mcp:goodhub-mcp-plugin-core:0.6.1")

    // FusedLocationProviderClient（定位平台源）；版本与生产壳 geolocator 的 GMS
    // 依赖缓存对齐，本机已缓存 21.2.0 及其传递依赖。
    implementation("com.google.android.gms:play-services-location:21.2.0")

    // 高德原生 SDK（2026-12-22 裁决：Lite3dMap 三合一离线 AAR → 完整版 Maven 三件套）。
    // 完整版解锁 setOnPOIClickedListener（点 POI 弹收藏框预填）；Search 9.7.1 为
    // Maven 可用最高（离线件为 9.8.1，逆地理 API 兼容已编译验证）；Location 与
    // 离线件同版。运行时鉴权仍需 Native Key（manifest meta-data，见 .env 的
    // AMAP_NATIVE_KEY）；缺 Key 时 SDK 初始化失败由调用方 fail-closed。
    // 16KB 页适配（2026-12-25）：9.8.3 的 libAMapSDK_MAP so 为 4KB 对齐，真机告警；
    // 升官网三件套合并 AAR 11.3.300（arm64 so 已 16KB 对齐，含 map+search+location 全部类），
    // search 9.7.1 依赖随之移除（类已并入合并包，防双源冲突）。
    implementation("com.amap.api:3dmap:$amap3dmapVersion")
    // 低版本（非合并包）轮次：search 类不在 3dmap 内，须补回 search 依赖
    //（location 类 3dmap 自带，禁再挂 location 包——checkDebugDuplicateClasses 冲突）。
    if (amap3dmapVersion != "11.3.300") {
        implementation("com.amap.api:search:9.7.1")
    }

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    // 次级入口行需要 Cloud/Explore/Straighten/SwapHoriz 等 extended 图标（core 集不含）；
    // R8 收缩后 release 体积仅保留实际引用项。
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    // S2-2 地基：ViewModel/StateFlow 承载层（MAD 裁决①）+ SavedStateHandle 进程恢复
    // + collectAsStateWithLifecycle 生命周期安全订阅（coding-standards §2.1）。
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-savedstate:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    // Preferences DataStore（MAD 裁决③ 2026-11-11：接管 SharedPreferences 设置持久化；
    // 端口签名不动——SettingsKv 同步面经 runBlocking(IO) 适配，旧 goodtools_settings
    // 一次性迁移进 DataStore）。纯 Android 库，仅 :app 适配层使用（R4 :core 不碰）。
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // Baseline Profile 官方链路三件套之三（profileinstaller）：APK 内嵌 profile 在安装时
    // 被 PackageManager dexopt 消费（minSdk 34 = 安装时编译路径全覆盖）；本库承担旧路径
    // 回退与 profile 写入重试，按官方推荐挂链路。
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")

    // profile 生成源接线：:baselineprofile 测试模块产物经本配置进 app 源集；
    // 生成命令 = ./gradlew :app:generateBaselineProfile（GMD api35 无人值守跑）。
    baselineProfile(project(":baselineprofile"))

    // :app 端口层 JVM 单测（与 :core 共用 JUnit5 BOM，无设备可跑）。
    testImplementation(platform("org.junit:junit-bom:5.10.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    // ViewModel 协程单测：viewModelScope 需注入 Main 调度器（Dispatchers.setMain）。
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")

    debugImplementation("androidx.compose.ui:ui-tooling")

    // app-debug-bridge（AI 自动化调试桥，debug-only）：loopback HTTP 服务，AI 客户端
    // 经 adb forward 读 UI 语义树/截图/日志并下发语义动作。release 由库内 BuildConfig
    // DEBUG 硬拒不暴露。mavenLocal 坐标（源仓 /home/zzh/app/app_debug_bridge，升版
    // 须在其仓重跑 publishToMavenLocal——Gradle 8.7 + AGP 8.5，与本仓 Gradle 9.3 不兼容）。
    // 0.4.5：A 清单四项缺口（动作契约端点 / plan 回显补 inputBindings / 断言失败结构化
    // actual+candidates / retry 幂等安全校验）。
    // 0.4.6：C2 纯语义手势通道（DebugNodeAction 默认方法，宿主旧投影零改动可编译）+
    // /debug/actions?contractVersion 协商 + PlanStep.maxAttempts / StepTrace.attempts
    //（仅幂等步，提交期与执行器双层校验）。SDK Q7 硬裁决：P0 三连（意图规划/断言判定/
    // scenario+报告）归外部 Runner/CLI/CI 自建；C1 独立 Compose artifact、主线程 IdleHandler
    // 为挂起项；编译期零引用护栏归属宿主 app 仓。宿主侧验证见 DebugBridgeGapCoverageTest。
    // 0.4.7：P1 三缺口补齐——stableId 稳定节点标识（testTag→key→语义路径哈希，ui-tree 透出）、
    // RunFixture 夹具接缝（beforeRun 失败即 FAILED / afterRun 失败仅记 lifecycleErrors）、
    // 录制回放（GET /debug/runs/{id}/script 导出成功步骤，steps POST 回 /debug/runs 重放）。
    // 0.4.9：四项缺口收口——视觉回归 /debug/visual/baseline|list|diff（会话内存态）、
    // P2-1 降级语义收紧（settleStrictOnMissingNode opt-in，拒降级判 settle_degraded_refused）、
    // 自愈锚点（PlanStep.selfHeal opt-in，失败按候选锚点换锚重派 ≤3 次）、
    // Compose 采集器下沉 artifact（C1 挂起项收口，宿主投影层删除，改用 ComposeSemanticsCollector）。
    // 0.5.0：能力平面演进里程碑（Expand-Contract，存量宿主零改动升级）——敏感参数留痕掩码
    //（argsSpec sensitive）、新增可选注入端口 nodeMatcher/overlayStackProvider/conditionsProvider
    //（宿主未接线则行为不变）、能力图声明扩展（opensOverlayNodeId / POP 关闭边）。
    // 0.5.1：自动化测试 SDK 完善项——ui_contains 加 regex 参数（spec 验收断言：坐标正则
    // 不出现/入口文案断言），其余 0.5.0 能力平面不变。
    debugImplementation("com.appdebugbridge:app-debug-bridge:0.5.6")
    // Compose 采集器下沉（debug-only，api(:library) 自动带上本体依赖）
    // 0.5.1 轮未变（采集器无改动，其 POM 传递解析本体 0.5.1）
    debugImplementation("com.appdebugbridge:app-debug-bridge-compose:0.5.0")
}

tasks.withType<Test> {
    useJUnitPlatform()
}

// debugTest：debug 变体单测源集（AGP 不自动建立 per-build-type 单测源集，显式登记）。
// 只挂 compileDebugUnitTestKotlin——releaseUnitTest 看不到本目录，保持「release 编译
// 零桥接类引用」的源集隔离（同 src/debug 与 app-debug-bridge debugImplementation 纪律）。
// 惰性匹配：AGP 9 任务注册晚于配置期，tasks.named 立即解析会 not found。
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>()
    .matching { it.name == "compileDebugUnitTestKotlin" }
    .configureEach { source("src/debugTest/kotlin") }
