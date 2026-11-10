// 日历子页组件：单日格、当日离线事实卡与当日只读快照卡。
package com.goodhub.goodtools

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.core.calendar.CalendarErr
import com.goodhub.goodtools.core.ports.CalendarDayCell
import com.goodhub.goodtools.core.ports.CalendarSnapshotView
import com.goodhub.goodtools.core.ports.DayFacts
import com.goodhub.goodtools.core.ports.DayKind

@Composable
fun DayCellView(
    cell: CalendarDayCell,
    selected: Boolean,
    isToday: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val alpha = if (cell.isCurrentMonth) 1f else 0.4f
    val color = LocalContentColor.current.copy(alpha = alpha)
    Card(modifier = modifier.padding(2.dp).clickable { onClick() }) {
        Column(
            modifier = Modifier
                .padding(4.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val prefix = if (selected) "•" else ""
            Text(
                "$prefix${cell.dayOfMonth}",
                color = color,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                cell.lunarLabel.take(4),
                color = color,
                style = MaterialTheme.typography.labelSmall,
            )
            val badge = when (cell.kind) {
                DayKind.workday -> "班"
                DayKind.holiday -> "休"
                DayKind.normal -> ""
            }
            if (badge.isNotEmpty()) {
                Text(badge, color = color, style = MaterialTheme.typography.labelSmall)
            }
            if (isToday) {
                Text("今", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
fun DayFactsCard(date: String, facts: DayFacts) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("离线信息：$date", style = MaterialTheme.typography.titleMedium)
            Text("农历 / 节气角标：${facts.lunarLabel.ifEmpty { "—" }}")
            Text("节气：${facts.solarTerm.ifEmpty { "—" }}")
            val kindText = when {
                facts.isHoliday -> "法定节假日"
                facts.isWorkday -> "调休补班"
                else -> "普通日"
            }
            Text("日性质：$kindText")
            val name = facts.holidayName
            if (name != null) Text("名称：$name")
            val description = facts.description
            if (description != null) Text("说明：$description")
        }
    }
}

@Composable
fun CalendarSnapshotCard(view: CalendarSnapshotView?, loading: Boolean) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("当日只读快照", style = MaterialTheme.typography.titleMedium)
            if (loading) {
                Text("读取中…")
            } else if (view == null) {
                Text("点选日期查看事件、重要标记与子源告警。")
            } else if (view.errorCode != null) {
                val code = view.errorCode ?: "ERROR"
                Text("$code：${view.message ?: "未知错误"}")
            } else {
                if (view.events.isEmpty() && view.markers.isEmpty()) {
                    Text("当日无事件与标记")
                }
                for (event in view.events) {
                    Text("${event.timeText}  ${event.title}")
                    val feedName = event.feedName
                    if (feedName != null) Text("来源：$feedName")
                    val location = event.location
                    if (location != null) Text("地点：$location")
                    val description = event.description
                    if (description != null) Text("说明：$description")
                }
                for (marker in view.markers) {
                    Text("标记：${marker.title}（${marker.category}）")
                }
                for (warning in view.warnings) {
                    Text("告警：$warning")
                }
                if (view.warnings.any { it.contains(CalendarErr.permissionDenied) }) {
                    Button(onClick = {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                    }) { Text("去系统设置授权") }
                }
            }
        }
    }
}
