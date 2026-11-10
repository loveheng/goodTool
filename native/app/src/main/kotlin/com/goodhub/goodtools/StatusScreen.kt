// MCP 调试服务控制面（对齐 lib/ui/mcp_service_page.dart）：设置页「关于」长按进入。
// 只读状态 + 服务启停，无设置写入口；令牌点按切换全文保留 P2-10 修复。
package com.goodhub.goodtools

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.goodhub.goodtools.core.mcp.McpCallEvent
import com.goodhub.goodtools.core.mcp.McpController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class McpStatus(
    val running: Boolean,
    val port: Int,
    val endpoint: String,
    val token: String?,
    val lastError: String?,
)

private fun statusOf(controller: McpController) = McpStatus(
    running = controller.running,
    port = controller.port,
    endpoint = controller.endpoint,
    token = controller.token,
    lastError = controller.lastError,
)

@Composable
fun McpServiceScreen(
    controller: McpController,
    onBack: () -> Unit,
    showBack: Boolean = true,
) {
    var revision by remember { mutableStateOf(0) }
    val events = remember { mutableStateListOf<McpCallEvent>() }
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    DisposableEffect(controller) {
        val main = Handler(Looper.getMainLooper())
        // 内核回调可能来自 Binder / HTTP 线程，统一切主线程再动 Compose 状态。
        val change = McpController.Listener { main.post { revision++ } }
        val call = McpController.CallEventListener { event ->
            main.post {
                events.add(0, event)
                if (events.size > 20) events.removeAt(events.lastIndex)
            }
        }
        controller.addListener(change)
        controller.addCallEventListener(call)
        onDispose {
            controller.removeListener(change)
            controller.removeCallEventListener(call)
        }
    }

    // revision 变化即重取快照（McpController 的 Listener 无 payload，状态本体在读侧）。
    val status = remember(revision) { statusOf(controller) }
    val runningText = if (status.running) "运行中" else "已停止"
    val runningColor = if (status.running) AppPalette.l1Ok else AppPalette.terminalMuted
    // 令牌默认掩码；点按行切换全文（P2-10：掩码导致 token 无全文途径，无法配进 MCP 客户端）。
    var revealToken by remember { mutableStateOf(false) }
    val tokenText = status.token?.let { if (revealToken) it else "${it.take(4)}••••••••" } ?: "未生成"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(AppDimens.space16),
    ) {
        PageHeader(
            title = "MCP 调试服务",
            subtitle = "仅调试用，不随 app 启动自启；桌面端经 adb 直连",
            showBack = showBack,
        )

        SectionCard(title = "MCP 服务") {
            Text(
                "开启后桌面端经 adb 直连，仅绑定回环地址，不做 Wi-Fi 连接。",
                style = AppType.compact,
                color = AppPalette.onSurfaceVariant,
            )
            Spacer(Modifier.height(AppDimens.space8))
            Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
                TelemetryText(runningText, color = runningColor)
                TelemetryText("端口 ${status.port}")
            }
            Spacer(Modifier.height(AppDimens.space8))
            TelemetryText(status.endpoint)
            Spacer(Modifier.height(AppDimens.space8))
            Text(
                "令牌：$tokenText（点按切换全文）",
                style = AppType.compact,
                color = AppPalette.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { revealToken = !revealToken }
                    .padding(vertical = AppDimens.space8),
            )
            val errorText = status.lastError
            if (!errorText.isNullOrBlank()) {
                ErrorLine(code = "MCP", message = errorText)
                Spacer(Modifier.height(AppDimens.space8))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
                Button(
                    onClick = {
                        Thread {
                            if (status.running) controller.disable() else controller.enable()
                        }.start()
                    },
                ) { Text(if (status.running) "停止" else "启动") }
                OutlinedButton(onClick = { Thread { controller.regenerateToken() }.start() }) {
                    Text("重生成令牌")
                }
            }
        }

        SectionCard(title = "桌面直连步骤") {
            Text("① 本页点「启动」，确认状态为运行中", style = AppType.compact, color = AppPalette.onSurface)
            TelemetryText("adb forward tcp:8765 tcp:8765", modifier = Modifier.padding(vertical = AppDimens.space4))
            Text("② 桌面 Agent 连接以下端点并携带令牌", style = AppType.compact, color = AppPalette.onSurface)
            TelemetryText(status.endpoint, modifier = Modifier.padding(vertical = AppDimens.space4))
            Text(
                "方向为「主机 → 设备」；reverse 会占住设备端 8765 导致绑定失败。",
                style = AppType.micro,
                color = AppPalette.textMuted,
            )
        }

        SectionCard(title = "生产通道") {
            Text(
                "Binder 直连 :core（随宿主调起，零鉴权、不经 Flutter 引擎）",
                style = AppType.compact,
                color = AppPalette.onSurfaceVariant,
            )
            Text(
                "工具面 4 域 33 action 与调试通道共用同一份装配",
                style = AppType.micro,
                color = AppPalette.textMuted,
            )
        }

        SectionCard(title = "最近调用") {
            if (events.isEmpty()) {
                EmptyState("暂无调用记录", "工具被调用后在此按时间倒序显示")
            } else {
                for (event in events.take(8)) {
                    val time = timeFormat.format(Date(event.ts))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(AppDimens.space8),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        modifier = Modifier.padding(vertical = AppDimens.space4),
                    ) {
                        TelemetryText(time)
                        Text(
                            event.name,
                            style = AppType.telemetry,
                            color = AppPalette.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            if (event.ok) "成功" else "失败",
                            style = AppType.telemetry,
                            color = if (event.ok) AppPalette.l1Ok else AppPalette.danger,
                        )
                        TelemetryText("${event.elapsedMs}ms")
                    }
                }
            }
        }
    }
}
