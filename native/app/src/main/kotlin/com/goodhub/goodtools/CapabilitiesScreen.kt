// 能力 hub：四张域卡（图标 + 摘要 + 依赖 + 首页钉选），对齐 lib/ui/capabilities_page.dart。
// 钉选写经 SettingsPort → CommandGateway.dispatchUser（唯一写入口，AI 侧不可触达）。
package com.goodhub.goodtools

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector

private data class DomainEntry(
    val name: String,
    val summary: String,
    val dependency: String,
    val domain: String,
    val icon: ImageVector,
)

private fun domainEntries(): List<DomainEntry> = listOf(
        DomainEntry("计算器", "表达式求值 + 单位换算，Decimal 精确主链路", "无需任何依赖", "calculator", Icons.Filled.Edit),
        DomainEntry("日历", "某日事件与重要标记快照（只读）", "需日历读取权限", "calendar", Icons.Filled.DateRange),
        DomainEntry("地图", "搜索选点 · 静态图 · 路线 · 测距 · 坐标纠偏", "高德 Web Key（设置页配置）", "geo", Icons.Filled.LocationOn),
        DomainEntry("天气", "实时天气 + 逐日预报 + 气象预警", "需和风天气 Key 与 Host", "weather", Icons.Filled.Info),
    )

@Composable
fun CapabilitiesScreen(
    settingsPort: SettingsPort,
    pinned: String,
    onPinned: (String) -> Unit,
    onOpenDomain: (String) -> Unit,
    onMessage: (String) -> Unit = {},
) {
    val entries = domainEntries()
    val main = remember { Handler(Looper.getMainLooper()) }

    fun pin(entry: DomainEntry) {
        Thread {
            val result = settingsPort.setHomePinnedDomain(entry.domain)
            main.post {
                if (result.ok) {
                    onPinned(entry.domain)
                    onMessage("已将「${entry.name}」钉到首页")
                } else {
                    onMessage("${result.errorCode ?: "WRITE_FAILED"}：${result.message ?: "钉选失败"}")
                }
            }
        }.start()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(AppDimens.space12),
    ) {
        PageHeader(title = "能力", subtitle = "不依赖外部模型，自行验证内核正确性；与 Agent 侧 MCP 工具面共享同一内核")
        Text(
            "四域入口均可自验；地图页高德 REST 静态图 / LBS 先行，原生 SDK 交互画布待 Native Key 到位后接入。",
            style = AppType.micro,
            color = AppPalette.textMuted,
        )
        for (entry in entries) {
            val isPinned = pinned == entry.domain
            SectionCard(
                title = entry.name,
                modifier = Modifier.clickable { onOpenDomain(entry.domain) },
                trailing = {
                    IconButton(onClick = { pin(entry) }) {
                        Icon(
                            Icons.Filled.Star,
                            contentDescription = if (isPinned) "已钉在首页" else "钉到首页",
                            tint = if (isPinned) AppPalette.l1Ok else AppPalette.textMuted,
                        )
                    }
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "进入${entry.name}",
                        tint = AppPalette.textMuted,
                    )
                },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(entry.icon, contentDescription = null, tint = AppPalette.l1Info)
                    Spacer(Modifier.width(AppDimens.space8))
                    Text(entry.summary, style = AppType.compact, color = AppPalette.onSurface)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = AppDimens.space8),
                ) {
                    Text(
                        "依赖：${entry.dependency}",
                        style = AppType.micro,
                        color = AppPalette.textMuted,
                        modifier = Modifier.weight(1f),
                    )
                    if (isPinned) {
                        Text("首页快捷", style = AppType.micro, color = AppPalette.l1Ok)
                    }
                }
            }
        }
    }
}
