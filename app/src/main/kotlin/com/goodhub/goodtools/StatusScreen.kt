// MCP 调试服务控制面（对齐 lib/ui/mcp_service_page.dart）：设置页「关于」长按进入。
// 只读状态 + 服务启停，无设置写入口；令牌点按切换全文保留 P2-10 修复。
package com.goodhub.goodtools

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import com.goodhub.goodtools.core.mcp.McpCallEvent
import com.goodhub.goodtools.core.mcp.McpController
import com.goodhub.goodtools.core.ports.BinderConnectionState
import com.goodhub.goodtools.core.ports.BinderStatusPort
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
    binderStatus: BinderStatusPort,
    onBack: () -> Unit,
    showBack: Boolean = true,
) {
    var revision by remember { mutableStateOf(0) }
    var showRegenConfirm by remember { mutableStateOf(false) }
    var regenNotice by remember { mutableStateOf<String?>(null) }
    val events = remember { mutableStateListOf<McpCallEvent>() }
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val scope = rememberCoroutineScope()

    DisposableEffect(controller) {
        // 内核回调可能来自 Binder / HTTP 线程，统一切主线程再动 Compose 状态。
        val change = McpController.Listener { scope.launch { revision++ } }
        val call = McpController.CallEventListener { event ->
            scope.launch {
                events.add(0, event)
                if (events.size > 20) events.removeAt(events.lastIndex)
            }
        }
        controller.addListener(change)
        controller.addCallEventListener(call)
        // Binder 断连透出（ui-rewrite #23）：状态经端口单点上报，回调统一切主线程刷新快照。
        val binderChange: () -> Unit = { scope.launch { revision++ } }
        binderStatus.addListener(binderChange)
        onDispose {
            controller.removeListener(change)
            controller.removeCallEventListener(call)
            binderStatus.removeListener(binderChange)
        }
    }
    // 回到前台强制刷新：轮询式快照可能滞后（如服务被系统杀掉仍显示运行中）。
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) revision++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // revision 变化即重取快照（McpController 的 Listener 无 payload，状态本体在读侧）。
    val status = remember(revision) { statusOf(controller) }
    val runningText = if (status.running) "运行中" else "已停止"
    val runningColor = if (status.running) AppPalette.l1Ok else AppPalette.terminalMuted
    // Binder 生产通道状态（ui-rewrite #23）：断连显眼（danger），未连接弱化（muted）。
    val binderText = when (binderStatus.state) {
        BinderConnectionState.UNBOUND -> "未连接"
        BinderConnectionState.CONNECTED -> "已连接"
        BinderConnectionState.DISCONNECTED -> "已断连"
    }
    val binderColor = when (binderStatus.state) {
        BinderConnectionState.CONNECTED -> AppPalette.l1Ok
        BinderConnectionState.DISCONNECTED -> AppPalette.danger
        BinderConnectionState.UNBOUND -> AppPalette.terminalMuted
    }
    val binderTime = binderStatus.lastChangedAt?.let { " · " + timeFormat.format(Date(it)) } ?: ""
    // 令牌默认掩码；点按行切换全文（P2-10：掩码导致 token 无全文途径，无法配进 MCP 客户端）。
    // 全文展示 30 秒后自动回掩码：防旁人瞥屏泄露，也免去用户手动收回。
    var revealToken by remember { mutableStateOf(false) }
    LaunchedEffect(revealToken) {
        if (revealToken) {
            kotlinx.coroutines.delay(30_000)
            revealToken = false
        }
    }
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
                "开启后桌面端经 adb 直连（回环地址，不做 Wi-Fi 连接）。",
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
            Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
                TelemetryText(binderText + binderTime, color = binderColor)
                TelemetryText("Binder 生产通道")
            }
            Spacer(Modifier.height(AppDimens.space8))
            Text(
                "令牌：$tokenText（点按切换全文）",
                style = AppType.compact,
                color = AppPalette.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        onClickLabel = if (revealToken) "隐藏令牌" else "显示令牌全文",
                        role = androidx.compose.ui.semantics.Role.Button,
                    ) { revealToken = !revealToken }
                    .padding(vertical = AppDimens.space8),
            )
            val errorText = status.lastError
            if (!errorText.isNullOrBlank()) {
                ErrorLine(code = "MCP", message = errorText)
                Spacer(Modifier.height(AppDimens.space8))
            }
            // 卡内分段：状态区（遥测/端点/令牌）与操作区（按钮/反馈）之间 hairline 分隔。
            AppDivider()
            Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space8)) {
                // 启停在途禁用 + 结果反馈：enable/disable 同步执行落后台线程，
                // 完成后切主线程刷新 revision（触发快照重读）并告知结果。
                var toggleBusy by remember { mutableStateOf(false) }
                Button(
                    enabled = !toggleBusy,
                    onClick = {
                        toggleBusy = true
                        val starting = !status.running
                        Thread {
                            val error = if (starting) controller.enable() else {
                                controller.disable(); null
                            }
                            scope.launch {
                                toggleBusy = false
                                regenNotice = if (error == null) {
                                    if (starting) "服务已启动" else "服务已停止"
                                } else "启动失败：$error"
                            }
                        }.start()
                    },
                ) { Text(if (toggleBusy) "切换中…" else if (status.running) "停止" else "启动") }
                OutlinedButton(onClick = { showRegenConfirm = true }) {
                    Text("重生成令牌")
                }
            }
            // 结果反馈统一走 FeedbackBanner（成功 L1 / 失败 danger，页内反馈单一语言）——
            // 旧实现恒用 l2Warn 警示色，「服务已启动」这类成功事件被误标为警示。
            regenNotice?.let {
                FeedbackBanner(it, ok = !it.startsWith("启动失败"))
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
            // 生产通道并卡：2 行低密度说明独占一卡过碎，降级为直连步骤卡尾附注。
            AppDivider(modifier = Modifier.padding(vertical = AppDimens.space4))
            Text(
                "生产通道：Binder 直连 :core（随宿主调起，依赖同签名宿主），工具面与调试通道共用同一份装配。",
                style = AppType.micro,
                color = AppPalette.textMuted,
            )
        }

        SectionCard(title = "最近调用") {
            if (events.isEmpty()) {
                EmptyState("暂无调用记录", "工具被调用后在此按时间倒序显示")
            } else {
                events.take(8).forEachIndexed { eventIdx, event ->
                    // 行间 hairline：调用记录是多行数据列表，线比空隙更可扫读。
                    if (eventIdx > 0) AppDivider()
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

        // 重生成确认：旧令牌立即失效会断连全部桌面 Agent，不可一键误触。
        if (showRegenConfirm) {
            AlertDialog(
                onDismissRequest = { showRegenConfirm = false },
                title = { Text("重生成令牌？") },
                text = { Text("旧令牌立即失效，所有桌面 Agent 将断连，需在桌面端更新令牌后才能重连。") },
                confirmButton = {
                    TextButton(onClick = {
                        showRegenConfirm = false
                        Thread {
                            controller.regenerateToken()
                            scope.launch {
                                regenNotice = "令牌已重生成（旧令牌已失效）：请同步更新桌面 Agent 的令牌"
                            }
                        }.start()
                    }) { Text("重生成") }
                },
                dismissButton = {
                    TextButton(onClick = { showRegenConfirm = false }) { Text("取消") }
                },
            )
        }
    }
}
