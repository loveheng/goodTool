// 状态可见 + MCP 调试服务控制面（只读状态 + 服务启停，无设置写入口）。
package com.goodhub.goodtools

import android.os.Handler
import android.os.Looper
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
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
fun StatusScreen(controller: McpController) {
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
    val tokenText = status.token?.let { "${it.take(4)}••••••••" } ?: "未生成"
    val errorText = status.lastError

    Column(
        modifier = Modifier
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("goodTools · 原生壳", style = MaterialTheme.typography.headlineSmall)
        Text("前台服务保活 + 内嵌 MCP 服务端内核（阶段 2）")

        Card(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("MCP 调试服务", style = MaterialTheme.typography.titleMedium)
                Text("状态：$runningText")
                Text("端口：${status.port}")
                Text("端点：${status.endpoint}")
                Text("令牌：$tokenText")
                if (!errorText.isNullOrBlank()) Text("最近错误：$errorText")
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            Thread {
                                if (status.running) controller.disable() else controller.enable()
                            }.start()
                        },
                    ) { Text(if (status.running) "停止服务" else "启动服务") }
                    Button(onClick = { Thread { controller.regenerateToken() }.start() }) {
                        Text("重生成令牌")
                    }
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("生产通道", style = MaterialTheme.typography.titleMedium)
                Text("Binder 直连 :core（随宿主调起，零鉴权、不经 Flutter 引擎）")
                Text("工具面 4 域 33 action 与调试通道共用同一份装配")
            }
        }

        Text("最近调用", style = MaterialTheme.typography.titleMedium)
        if (events.isEmpty()) {
            Text("暂无调用记录")
        } else {
            for (event in events.take(8)) {
                val time = timeFormat.format(Date(event.ts))
                val result = if (event.ok) "成功" else "失败"
                Text("$time  ${event.name}  ${event.elapsedMs}ms  $result")
            }
        }
    }
}
