// 能力 hub：四张域卡（图标 + 摘要 + 依赖 + 首页钉选），对齐 lib/ui/capabilities_page.dart。
// 钉选写经 SettingsPort → CommandGateway.dispatchUser（唯一写入口，AI 侧不可触达）。
package com.goodhub.goodtools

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag

internal data class DomainEntry(
    val name: String,
    val summary: String,
    val dependency: String,
    val domain: String,
    val icon: ImageVector,
)

/** 域详情页卡片清单——域页面的唯一声明处：能力 hub 卡片与调试桥页面白名单（DOMAIN_IDS）
 *  均从此派生；新增域页面只加一张卡片，桥侧自动注册，无需另行登记。 */
internal fun domainEntries(): List<DomainEntry> = listOf(
        DomainEntry("计算器", "表达式求值 + 单位换算，结果精确无浮点误差", "无需任何依赖", "calculator", Icons.Filled.Edit),
        DomainEntry("日历", "某日事件与重要标记快照（只读）", "需日历读取权限", "calendar", Icons.Filled.DateRange),
        DomainEntry("地图", "搜索选点 · 四模态路线 · 测距 · 收藏 · 坐标纠偏", "需高德 Web Key（设置页配置）", "geo", Icons.Filled.LocationOn),
        DomainEntry("天气", "实时天气 + 逐日预报 + 气象预警", "需和风天气 Key", "weather", Icons.Filled.Info),
    )

/** 域详情页 id 集合（调试桥 PAGE_NAMES 自动派生此源）。 */
internal val DOMAIN_IDS: Set<String> = domainEntries().map { it.domain }.toSet()

@Composable
fun CapabilitiesScreen(
    settingsPort: SettingsPort,
    pinned: String,
    onPinned: (String) -> Unit,
    onOpenDomain: (String) -> Unit,
    onMessage: (String) -> Unit = {},
) {
    val entries = domainEntries()
    val scope = rememberCoroutineScope()

    var pinning by remember { mutableStateOf<String?>(null) }
    fun pin(entry: DomainEntry) {
        if (pinning != null) return // 防连点：在途写未回前不重入（对齐旧版 _pinning）。
        pinning = entry.domain
        Thread {
            val result = settingsPort.setHomePinnedDomain(entry.domain)
            scope.launch {
                pinning = null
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
        PageHeader(title = "能力", subtitle = "四域工具 · 与桌面 Agent 共享同一内核")
        for (entry in entries) {
            val isPinned = pinned == entry.domain
            SectionCard(
                title = entry.name,
                // testTag：调试桥 AI 自动化测试锚点（tag 与路由白名单 domain id 同源）
                modifier = Modifier
                    .clickable { onOpenDomain(entry.domain) }
                    .testTag("domain_${entry.domain}"),
                trailing = {
                    // 图钉 48dp 热区与整卡点击区相邻：chevron 先行弱化（无热区语义），
                    // 再留 8dp 间距隔离图钉，防止点「进入」误触换钉。
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = AppPalette.textMuted.copy(alpha = 0.6f),
                        modifier = Modifier.padding(end = AppDimens.space8),
                    )
                    IconButton(onClick = { pin(entry) }) {
                        Icon(
                            Icons.Filled.Star,
                            contentDescription = if (isPinned) "已钉在首页" else "钉到首页",
                            tint = if (isPinned) AppPalette.l1Ok else AppPalette.textMuted,
                        )
                    }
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
                        when {
                            entry.dependency.contains("无需") -> "无需额外配置，打开即用"
                            else -> "依赖：${entry.dependency}"
                        },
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
