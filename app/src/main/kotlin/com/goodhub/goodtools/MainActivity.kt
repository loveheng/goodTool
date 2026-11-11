// 应用入口：单点装配 → 暗色主题 → AppShell。
// 零 navigation-compose：抽屉 / Tab / 子页状态由 AppShell 单点持有，避免多通道装配漂移。
package com.goodhub.goodtools

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val runtime = GoodToolsApp.runtime(this)
        // 前台 Activity 才恢复 HTTP 调试服务开关；Binder 通道不依赖本控。
        runtime.restoreIfNeeded()
        setContent {
            GoodToolsTheme {
                Surface(Modifier.fillMaxSize(), color = AppPalette.surface) {
                    AppShell(runtime)
                }
            }
        }
    }
}
