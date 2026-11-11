// 应用入口：单点装配 → 暗色主题 → AppShell。
// 零 navigation-compose：抽屉 / Tab / 子页状态由 AppShell 单点持有，避免多通道装配漂移。
package com.goodhub.goodtools

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    // S0-3：Android 13+ 前台通知需 POST_NOTIFICATIONS 运行时授权；未授权时前台通知不显示，
    // 但内核回环服务仍可运行，故授权结果不强制拦截（fail-open，与 McpForegroundService 取舍一致）。
    private val notificationsPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* 结果不拦截：未授权仅不显示前台通知，不影响内核回环服务 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ensureNotificationPermission()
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

    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationsPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
