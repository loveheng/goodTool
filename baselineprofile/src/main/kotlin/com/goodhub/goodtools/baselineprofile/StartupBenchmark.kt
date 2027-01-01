package com.goodhub.goodtools.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 启动性能回归测试面（自动化验收位）：BaselineProfile vs None 编译模式冷启对比。
 * 本地跑 = ./gradlew :baselineprofile:connectedCheck（GMD api35）；
 * 真机最终验收位 = PLQ110 复测 TTFM（am start -W / 本 benchmark）。
 *
 * BaselineProfileMode.Require = profile 未进包时硬失败，作 profile 接线的机械断言。
 */
@RunWith(AndroidJUnit4::class)
class StartupBenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun startupNoCompilation() {
        startup(CompilationMode.None())
    }

    @Test
    fun startupBaselineProfile() {
        // 1.5.0 起 CompilationMode.BaselineProfile 嵌套类移除（jar 实证），
        // BaselineProfile 编译模式 = Partial(baselineProfileMode)。
        startup(CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require))
    }

    private fun startup(compilationMode: CompilationMode) {
        benchmarkRule.measureRepeated(
            packageName = StartupBaselineProfile.PACKAGE_NAME,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = compilationMode,
            startupMode = StartupMode.COLD,
            iterations = 5,
            setupBlock = {
                pressHome()
            },
        ) {
            startActivityAndWait()
            // 1.5.0 MacrobenchmarkScope 无 waitForIdle（jar 实证），走 UiDevice。
            device.waitForIdle()
        }
    }
}
