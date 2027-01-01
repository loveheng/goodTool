package com.goodhub.goodtools.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import org.junit.Rule
import org.junit.Test

/**
 * 启动型 Baseline Profile 采集（startup profile：includeInStartupProfile = true，
 * 额外吃 DEX 布局优化红利）。采集路径 = 冷启 → 首帧就绪 → 首屏交互面稳定，
 * 覆盖 Application/MainActivity/AppShell/首个 Tab（计算器账本页）组合链。
 *
 * 采集产物由 androidx.baselineprofile 插件收口进 :app 源集并随 release 打包；
 * 生成命令 = ./gradlew :app:generateBaselineProfile。
 */
class StartupBaselineProfile {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() {
        rule.collect(PACKAGE_NAME, includeInStartupProfile = true) {
            pressHome()
            startActivityAndWait()
            // 等首屏渲染稳定（首 Tab = 计算器账本页）后再收 profile。
            // 1.5.0 MacrobenchmarkScope 无 waitForIdle 便捷方法（jar 实证），走 UiDevice。
            device.waitForIdle()
        }
    }

    companion object {
        const val PACKAGE_NAME = "com.goodhub.goodtools"
    }
}
