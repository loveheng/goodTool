// 设置页（人前端唯一写面）：读走 SettingsRepository 类型化快照，
// 写一律经 SettingsPort → CommandGateway.dispatchUser（R1），凭证零明文回显。
// 对齐 lib/ui/settings_page.dart：就绪矩阵 + 分卡配置 + 关于长按进 MCP 调试服务。
package com.goodhub.goodtools

import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.Text
import com.goodhub.goodtools.core.mcp.SettingsKeys
import com.goodhub.goodtools.core.service.UserSettingsSnapshot

@Composable
fun SettingsScreen(
    port: SettingsPort,
    onOpenService: () -> Unit,
    onMessage: (String) -> Unit = {},
) {
    var snapshot: UserSettingsSnapshot by remember { mutableStateOf(port.snapshot()) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeOk by remember { mutableStateOf(true) }
    val main = remember { Handler(Looper.getMainLooper()) }
    val context = LocalContext.current

    fun applyResult(result: SettingsWriteResult) {
        snapshot = result.snapshot
        noticeOk = result.ok
        notice = if (result.ok) {
            "已保存（配置即时生效，无需重启服务）"
        } else {
            buildString {
                append(result.errorCode ?: "WRITE_FAILED")
                result.message?.let { append("：$it") }
                result.suggestion?.let { append("（$it）") }
            }
        }
        // snackbar 只发人话中文（内部英文相位名禁直出，ui-design §2）；错误码细节留在页内横幅。
        if (!result.ok) onMessage("配置写入失败，请检查输入后重试（详情见页内提示）")
    }

    // 写命令同步落 SharedPreferences / Keystore，放后台线程避免阻塞主线程；
    // 结果切主线程再动 Compose 状态。
    fun runWrite(block: () -> SettingsWriteResult, onDone: ((SettingsWriteResult) -> Unit)? = null) {
        Thread {
            val result = try {
                block()
            } catch (e: Exception) {
                SettingsWriteResult(
                    ok = false,
                    snapshot = port.snapshot(),
                    errorCode = "WRITE_EXCEPTION",
                    message = e.message,
                )
            }
            main.post {
                applyResult(result)
                onDone?.invoke(result)
            }
        }.start()
    }

    val calendarGranted = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) ==
        PackageManager.PERMISSION_GRANTED
    val locationGranted = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED
    // 被拒 ≠ 未请求（ui-design §3.4）：拒绝过至少一次（系统会弹 rationale 说明）即判
    // Denied 玫瑰色，与从未请求的 Missing 灰阶区分，用户才知道要去系统设置里开。
    fun permDenied(granted: Boolean, permission: String): Boolean {
        if (granted) return false
        val activity = context as? android.app.Activity ?: return false
        return activity.shouldShowRequestPermissionRationale(permission)
    }
    val calendarDenied = permDenied(calendarGranted, Manifest.permission.READ_CALENDAR)
    val locationDenied = permDenied(locationGranted, Manifest.permission.ACCESS_FINE_LOCATION)
    val amapReady = snapshot.credentialConfigured[SettingsKeys.amapWebKey] == true
    val weatherReady = snapshot.credentialConfigured[SettingsKeys.qweatherKey] == true
    val currentNotice = notice

    // 反馈横幅自动消退：常驻不消失会让用户无法确认结果属于哪次操作（3 秒后清空）。
    LaunchedEffect(currentNotice) {
        if (currentNotice != null) {
            kotlinx.coroutines.delay(3000)
            if (notice == currentNotice) notice = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(AppDimens.space16),
    ) {
        PageHeader(title = "设置", subtitle = "敏感配置仅用户本人可写；Agent 经 MCP 工具面写入会被拒")
        if (currentNotice != null) FeedbackBanner(currentNotice, noticeOk)

        SectionCard(title = "权限与配置") {
            Column(verticalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
                Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
                    ReadinessPill(
                        "定位",
                        when {
                            locationGranted -> Readiness.Ready
                            locationDenied -> Readiness.Denied
                            else -> Readiness.Missing
                        },
                        Modifier.weight(1f),
                    )
                    ReadinessPill(
                        "日历",
                        when {
                            calendarGranted -> Readiness.Ready
                            calendarDenied -> Readiness.Denied
                            else -> Readiness.Missing
                        },
                        Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
                    ReadinessPill("高德 Key", if (amapReady) Readiness.Ready else Readiness.Missing, Modifier.weight(1f))
                    ReadinessPill("和风 Key", if (weatherReady) Readiness.Ready else Readiness.Missing, Modifier.weight(1f))
                }
                // 状态以药丸为单一事实源：下方逐行小字与药丸完全重复，删（人类视角走查）。
            }
        }

        AmapCard(port, snapshot, onWriteThen = { block, done -> runWrite(block, done) })
        QweatherKeyCard(port, snapshot, onWriteThen = { block, done -> runWrite(block, done) })
        QweatherHostCard(port, snapshot) { block -> runWrite(block) }
        IdentityCard(port, snapshot) { block -> runWrite(block) }
        PrivacyCard(port, snapshot, onWriteThen = { block, done -> runWrite(block, done) })
        AboutCard(onOpenService)
    }
}
