// 阶段 2 设置页（人前端唯一写面）：读走 SettingsRepository 类型化快照，
// 写一律经 SettingsPort → CommandGateway.dispatchUser（R1），凭证零明文回显。
// 输入态由各卡片局部自持，写统一交本屏的 runWrite 切后台线程。
package com.goodhub.goodtools

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.core.service.UserSettingsSnapshot

@Composable
fun SettingsScreen(port: SettingsPort) {
    var snapshot: UserSettingsSnapshot by remember { mutableStateOf(port.snapshot()) }
    var notice by remember { mutableStateOf<String?>(null) }
    val main = remember { Handler(Looper.getMainLooper()) }

    fun applyResult(result: SettingsWriteResult) {
        snapshot = result.snapshot
        notice = if (result.ok) {
            "已保存（配置即时生效，无需重启服务）"
        } else {
            buildString {
                append(result.errorCode ?: "WRITE_FAILED")
                result.message?.let { append("：$it") }
                result.suggestion?.let { append("（$it）") }
            }
        }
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

    val currentNotice = notice
    val pinned = snapshot.homePinnedDomain ?: "日历（默认）"

    Column(
        modifier = Modifier
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("设置", style = MaterialTheme.typography.headlineSmall)
        Text("敏感配置仅用户本人可写；Agent 经 MCP 工具面写入会被拒。")
        if (currentNotice != null) Text(currentNotice)

        AmapCard(port, snapshot) { block -> runWrite(block) }
        QweatherCard(port, snapshot) { block -> runWrite(block) }
        IdentityCard(port, snapshot) { block -> runWrite(block) }
        PrivacyCard(port, snapshot) { block -> runWrite(block) }

        Text("首页快捷域：$pinned")
    }
}
