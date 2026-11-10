// 能力 hub：四张域卡入口。四域均已落地；地图页走高德 REST 静态图 / LBS 先行，
// 高德原生 SDK 交互画布待 Native Key 申请到位后接入（不探测运行态就绪）。
package com.goodhub.goodtools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private data class DomainEntry(
    val name: String,
    val summary: String,
    val dependency: String,
    val route: String,
)

@Composable
fun CapabilitiesScreen(
    onOpenCalculator: () -> Unit,
    onOpenCalendar: () -> Unit,
    onOpenWeather: () -> Unit,
    onOpenGeo: () -> Unit,
) {
    val entries = listOf(
        DomainEntry("计算器", "表达式求值 + 单位换算；草稿纸行模型，纯内核零依赖", "无", "calculator"),
        DomainEntry(
            "日历",
            "月格信息层（农历 / 节气 / 法定休班）+ 当日事件与标记只读快照",
            "无（离线信息层）；事件需 READ_CALENDAR",
            "calendar",
        ),
        DomainEntry(
            "地图",
            "静态图 + LBS 搜索 + 坐标纠偏（高德 REST 先行）",
            "高德 Web Key（设置页配置）",
            "geo",
        ),
        DomainEntry(
            "天气",
            "城市实时 / 逐日 / 预警 + 城市增删",
            "和风 Key + 账号专属 Host（设置页配置）",
            "weather",
        ),
    )

    Column(
        modifier = Modifier
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("能力", style = MaterialTheme.typography.headlineSmall)
        Text("四域入口均可自验；地图页静态图与 LBS 零 Native Key，高德原生 SDK 交互画布待 Key 到位后接入。")
        for (entry in entries) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(entry.name, style = MaterialTheme.typography.titleMedium)
                    Text(entry.summary)
                    Text("依赖：${entry.dependency}")
                    Button(
                        onClick = {
                            when (entry.route) {
                                "calculator" -> onOpenCalculator()
                                "calendar" -> onOpenCalendar()
                                "geo" -> onOpenGeo()
                                else -> onOpenWeather()
                            }
                        },
                    ) { Text("进入${entry.name}") }
                }
            }
        }
    }
}
