// 日历子页组件：单日格、当日离线事实卡与当日只读快照卡。
// 对齐 lib/ui/components/calendar_grid.dart：圆形日号、休/班语义色、密度角标位置。
package com.goodhub.goodtools

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.core.calendar.CalendarErr
import com.goodhub.goodtools.core.ports.CalendarDayCell
import com.goodhub.goodtools.core.ports.CalendarSnapshotView
import com.goodhub.goodtools.core.ports.DayFacts
import com.goodhub.goodtools.core.ports.DayKind

/** 跳应用详情设置页（权限引导的可操作兜底，不弹假授权）。 */
internal fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

@Composable
fun DayCellView(
    cell: CalendarDayCell,
    selected: Boolean,
    isToday: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 密度点档位 0..3（事件+标记计数映射），0 = 不渲染点行。 */
    densityLevel: Int = 0,
) {
    val alpha = if (cell.isCurrentMonth) 1f else 0.4f
    val dayColor = when {
        selected -> AppPalette.onStatus
        cell.kind == DayKind.holiday -> AppPalette.l2Accent
        cell.kind == DayKind.workday -> AppPalette.l1Info
        else -> AppPalette.onSurface.copy(alpha = alpha)
    }
    // badge 是机器码（holiday / adjusted_workday / solar_term / none），须翻成人话角标，
    // 否则月格会直出 "none" / "solar_term" 这类内部标识。
    val badgeText = when (cell.badge) {
        "holiday" -> "休"
        "adjusted_workday" -> "班"
        "solar_term" -> cell.solarTerm
        else -> ""
    }
    val subText = when {
        badgeText.isNotEmpty() -> badgeText
        cell.holidayName != null -> cell.holidayName ?: ""
        cell.solarTerm.isNotEmpty() -> cell.solarTerm
        else -> cell.lunarLabel.take(3)
    }
    val subColor = when {
        cell.kind == DayKind.holiday -> AppPalette.l2Accent
        cell.kind == DayKind.workday -> AppPalette.l1Info
        else -> AppPalette.onSurfaceVariant.copy(alpha = alpha)
    }

    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(vertical = AppDimens.space4),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.height(14.dp),
        ) {
            if (cell.dayOfMonth == 1) {
                Text(
                    "${cell.date.substring(5, 7).toIntOrNull() ?: 1}月",
                    style = AppType.micro,
                    color = AppPalette.textMuted,
                )
            }
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(32.dp)
                .background(
                    if (selected) AppPalette.l1Info else Color.Transparent,
                    CircleShape,
                )
                .then(
                    if (isToday && !selected) {
                        Modifier.border(AppDimens.borderWidth, AppPalette.l1Info, CircleShape)
                    } else {
                        Modifier
                    },
                ),
        ) {
            Text(
                cell.dayOfMonth.toString(),
                style = AppType.dayNumber,
                color = dayColor,
                textAlign = TextAlign.Center,
            )
        }
        Text(
            subText,
            style = AppType.micro,
            color = subColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        // 密度点行：1..3 档（事件+标记计数映射），双通道不只靠数量——点色区分。
        if (densityLevel > 0) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(top = 1.dp),
            ) {
                for (i in 0 until densityLevel.coerceIn(1, 3)) {
                    Box(
                        Modifier
                            .size(4.dp)
                            .background(
                                if (cell.isWorkday) AppPalette.l1Info else AppPalette.l2Accent,
                                CircleShape,
                            ),
                    )
                }
            }
        }
    }
}

@Composable
fun DayFactsCard(date: String, facts: DayFacts) {
    SectionCard(title = "离线信息") {
        TelemetryText(date, color = AppPalette.dataRef)
        Spacer(Modifier.height(AppDimens.space8))
        Text("农历 / 节气角标：${facts.lunarLabel.ifEmpty { "—" }}", style = AppType.listItem, color = AppPalette.onSurface)
        Text("节气：${facts.solarTerm.ifEmpty { "—" }}", style = AppType.listItem, color = AppPalette.onSurface)
        val kindText = when {
            facts.isHoliday -> "法定节假日"
            facts.isWorkday -> "调休补班"
            else -> "普通日"
        }
        Text("日性质：$kindText", style = AppType.listItem, color = AppPalette.onSurface)
        val name = facts.holidayName
        if (name != null) Text("名称：$name", style = AppType.listItem, color = AppPalette.onSurface)
        val description = facts.description
        if (description != null) {
            Text("说明：$description", style = AppType.micro, color = AppPalette.textMuted)
        }
    }
}

@Composable
fun CalendarSnapshotCard(
    view: CalendarSnapshotView?,
    loading: Boolean,
    onAuthorize: () -> Unit,
) {
    SectionCard(title = "当日只读快照") {
        when {
            loading -> LoadingLine()
            view == null -> EmptyState("点选日期查看事件、重要标记与子源告警")
            view.errorCode != null -> {
                ErrorLine(
                    code = view.errorCode ?: "ERROR",
                    message = view.message,
                    suggestion = "确认已授予日历读取权限后重新点选日期",
                )
                if (view.errorCode == CalendarErr.permissionDenied) {
                    Spacer(Modifier.height(AppDimens.space8))
                    Button(onClick = onAuthorize) { Text("去授权") }
                }
            }
            else -> {
                if (view.events.isEmpty() && view.markers.isEmpty()) {
                    EmptyState("无日程", "当日无事件与重要标记")
                }
                for (event in view.events) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = AppDimens.space4),
                    ) {
                        Column(Modifier.width(52.dp)) {
                            TelemetryText(event.timeText)
                            val feedName = event.feedName
                            if (feedName != null) {
                                Text(
                                    feedName,
                                    style = AppType.micro,
                                    color = AppPalette.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.width(AppDimens.space8))
                        Column(Modifier.weight(1f)) {
                            Text(event.title, style = AppType.listItem, color = AppPalette.onSurface)
                            val location = event.location
                            if (location != null) {
                                Text("地点：$location", style = AppType.micro, color = AppPalette.textMuted)
                            }
                            val description = event.description
                            if (description != null) {
                                Text(description, style = AppType.micro, color = AppPalette.textMuted, maxLines = 2)
                            }
                        }
                    }
                }
                for (marker in view.markers) {
                    Text(
                        "标记：${marker.title}（${marker.category}）",
                        style = AppType.compact,
                        color = AppPalette.l2Accent,
                    )
                }
                for (warning in view.warnings) {
                    Text("告警：$warning", style = AppType.micro, color = AppPalette.l2Warn)
                }
            }
        }
    }
}
