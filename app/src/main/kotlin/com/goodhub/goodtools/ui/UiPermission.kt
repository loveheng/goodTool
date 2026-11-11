// 统一运行时权限组件（S2-2 地基 · §4.0 权限组件）：首通道 = 运行时弹窗；
// 返回当前授权态与请求函数，调用方据此渲染 ReadinessPill / GuidanceCard 的「授权」动作。
// 替代各页手写 ActivityResultLauncher 与裸 Handler，权限态全局单源、离开页自愈重采。
package com.goodhub.goodtools.ui

import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * 统一权限状态：当前是否授权 + 触发请求的函数。
 * 离开页回到前台（ON_RESUME）重新采样，防用户在系统设置改权限后状态陈旧。
 */
data class RuntimePermissionState(val granted: Boolean, val request: () -> Unit)

@Composable
fun rememberRuntimePermission(permission: String): RuntimePermissionState {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember(permission) {
        mutableStateOf(ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { result ->
        granted = result
    }
    DisposableEffect(lifecycleOwner, permission) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return RuntimePermissionState(granted = granted) { launcher.launch(permission) }
}
