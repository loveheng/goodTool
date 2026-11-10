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
        if (!result.ok) onMessage("配置写入失败：${result.errorCode ?: "WRITE_FAILED"}")
    }

    // 写命令同步落 SharedPreferences / Keystore，放后台线程避免阻塞主线程；
    // 结果切主线程再动 Compose 状态。
    fun runWrite(block: () -> SettingsWriteResult) {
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
            main.post { applyResult(result) }
        }.start()
    }

    val calendarGranted = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) ==
        PackageManager.PERMISSION_GRANTED
    val locationGranted = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED
    val amapReady = snapshot.credentialConfigured[SettingsKeys.amapWebKey] == true
    val weatherReady = snapshot.credentialConfigured[SettingsKeys.qweatherKey] == true
    val currentNotice = notice
    val pinned = snapshot.homePinnedDomain ?: "日历（默认）"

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
                    ReadinessPill("定位", if (locationGranted) Readiness.Ready else Readiness.Missing, Modifier.weight(1f))
                    ReadinessPill("日历", if (calendarGranted) Readiness.Ready else Readiness.Missing, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
                    ReadinessPill("高德 Key", if (amapReady) Readiness.Ready else Readiness.Missing, Modifier.weight(1f))
                    ReadinessPill("和风 Key", if (weatherReady) Readiness.Ready else Readiness.Missing, Modifier.weight(1f))
                }
                Text("定位：${if (locationGranted) "已授权" else "未授权"} · 精确到设备位置", style = AppType.micro, color = AppPalette.textMuted)
                Text("日历：${if (calendarGranted) "已授权" else "未授权"} · 仅读系统日程", style = AppType.micro, color = AppPalette.textMuted)
                Text("高德 Key：${if (amapReady) "已配置" else "未配置"} · 静态图与 LBS 共用", style = AppType.micro, color = AppPalette.textMuted)
                Text("和风 Key：${if (weatherReady) "已配置" else "未配置"} · 天气与 Agent 同源", style = AppType.micro, color = AppPalette.textMuted)
            }
        }

        AmapCard(port, snapshot) { block -> runWrite(block) }
        QweatherKeyCard(port, snapshot) { block -> runWrite(block) }
        QweatherHostCard(port, snapshot) { block -> runWrite(block) }
        IdentityCard(port, snapshot) { block -> runWrite(block) }
        PrivacyCard(port, snapshot) { block -> runWrite(block) }
        AboutCard(onOpenService)

        Text(
            "首页快捷域：$pinned（在能力页点图钉切换）",
            style = AppType.micro,
            color = AppPalette.textMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = AppDimens.space8),
        )
    }
}
