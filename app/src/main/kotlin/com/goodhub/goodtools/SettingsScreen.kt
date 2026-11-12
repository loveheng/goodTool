// 设置页（人前端唯一写面）：读走 SettingsRepository 类型化快照，
// 写一律经 SettingsPort → CommandGateway.dispatchUser（R1），凭证零明文回显。
// 对齐 lib/ui/settings_page.dart：就绪矩阵 + 分卡配置 + 关于长按进 MCP 调试服务。
package com.goodhub.goodtools

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.Text
import com.goodhub.goodtools.core.mcp.SettingsKeys

@Composable
fun SettingsScreen(
    port: SettingsPort,
    onOpenService: () -> Unit,
    onMessage: (String) -> Unit = {},
) {
    // S2-2：写流程 + 快照/反馈态收敛至 ViewModel（进程恢复由 port 重读持久化配置）。
    val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(port))
    val snapshot by vm.snapshot.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val noticeOk by vm.noticeOk.collectAsStateWithLifecycle()
    val toast by vm.toast.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // 写失败 toast 桥接 onMessage（页面内横幅已含细节，toast 只发人话中文，ui-design §2）。
    LaunchedEffect(toast) {
        toast?.let { onMessage(it); vm.clearToast() }
    }
    // 反馈横幅自动消退：常驻不消失会让用户无法确认结果属于哪次操作（3 秒后清空）。
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(3000)
            if (vm.notice.value == notice) vm.clearNotice()
        }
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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(AppDimens.space16),
    ) {
        PageHeader(title = "设置", subtitle = "敏感配置仅用户本人可写；Agent 经 MCP 工具面写入会被拒")
        notice?.let { FeedbackBanner(it, noticeOk) }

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

        AmapCard(port, snapshot, onWriteThen = { block, done -> vm.runWrite(block, done) })
        QweatherKeyCard(port, snapshot, onWriteThen = { block, done -> vm.runWrite(block, done) })
        QweatherHostCard(port, snapshot) { block -> vm.runWrite(block) }
        IdentityCard(port, snapshot) { block -> vm.runWrite(block) }
        PrivacyCard(port, snapshot, onWriteThen = { block, done -> vm.runWrite(block, done) })
        IcsFeedsCard(port)
        AboutCard(onOpenService)
    }
}
