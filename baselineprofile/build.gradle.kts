// Baseline Profile 生成模块（com.android.test）：startup 型 profile 采集 + 启动回归
// benchmark 测试面（自动化验收位）。产物经 :app 的 baselineProfile(project(...)) 接线
// 进 APK；生成命令 = ./gradlew :app:generateBaselineProfile（GMD api35 无人值守跑）。
// 官方链路版本 = androidx.benchmark 1.5.0（settings.gradle.kts 统一声明）。
plugins {
    id("com.android.test")
    id("androidx.baselineprofile")
}

android {
    namespace = "com.goodhub.goodtools.baselineprofile"
    compileSdk = 36

    defaultConfig {
        minSdk = 34
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // 模拟器硬断言豁免（androidx.benchmark 默认拒 EMULATOR 设备跑基准）：本模块
        // 跑 GMD/本地模拟器（google_apis 镜像），benchmark 数据定位 = 接线冒烟 +
        // 同环境相对趋势回归；代表性度量归真机最终验收位（am start -W / benchmark）。
        testInstrumentationRunnerArguments["androidx.benchmark.suppressErrors"] = "EMULATOR"
    }

    // 采集目标 = :app（applicationId com.goodhub.goodtools）。
    targetProjectPath = ":app"
    // 生成期自充测：模块自身即 instrumentation 宿主，无需独立测试 APK 壳。
    experimentalProperties["android.experimental.self-instrumenting-test"] = true

    buildTypes {
        // 生成用变体（官方模板口径）：debuggable + release 回落签名。
        create("benchmark") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks.add("release")
        }
    }

    // GMD（Gradle Managed Device）：无真机在线时的生成设备路径（C2 裁决）。
    // 镜像复用本地 android-35/google_apis/x86_64；缺组件由插件自动补装。
    // DSL = testOptions.managedDevices.localDevices（AGP 9 容器改名，两轮实证）。
    testOptions {
        managedDevices {
            localDevices {
                create("api35") {
                    device = "Pixel 6"
                    apiLevel = 35
                    systemImageSource = "google-apis"
                }
            }
        }
    }
}

dependencies {
    implementation("androidx.benchmark:benchmark-macro-junit4:1.5.0")

    // instrumentation runner 面（benchmark-macro-junit4 不传递 androidx.test.ext，
    // 编译实证）：AndroidJUnit4 runner + instrumentation 宿主类。
    implementation("androidx.test.ext:junit:1.2.1")
    implementation("androidx.test:runner:1.6.2")

    // 1.5.0 把 UiDevice 操作上移父类 androidx.test.uiautomator.UiAutomatorTestScope
    //（MacrobenchmarkScope extends it），但其 POM 对 uiautomator 非 compile scope
    // 传递（编译实证：pressHome 可解析、device/waitForIdle Unresolved）——
    // 显式补 compile 依赖让父类进编译 classpath。
    implementation("androidx.test.uiautomator:uiautomator:2.3.0")
}

androidComponents {
    // 变体过滤已撤销：生成链路消费侧要求 BuildTypeAttr=release 测试组件，变体必须
    // 交由 androidx.baselineprofile 插件全权管理（自动建 nonMinifiedRelease——
    // 2027-01-01 实证：手工只留 benchmark 会令 releaseBaselineProfile 变体匹配失败）。
}