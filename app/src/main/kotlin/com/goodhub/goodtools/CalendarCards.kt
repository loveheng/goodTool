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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.core.calendar.CalendarErr
import com.goodhub.goodtools.core.ports.CalendarDayCell
import com.goodhub.goodtools.core.ports.CalendarSnapshotView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
    /** 1 号日格上方的「N月」小标：月份分隔签出现时抑制，避免头尾贴在一起重复。 */
    showMonthBadge: Boolean = true,
) {
    val alpha = if (cell.isCurrentMonth) 1f else 0.4f
    val dayColor = when {
        selected -> AppPalette.onStatus
        cell.kind == DayKind.holiday -> AppPalette.l2Accent
        cell.kind == DayKind.workday -> AppPalette.l1Info
        // 有事件日号变深通道（对齐旧版）：有日程/标记的日子用正常前景色。
        densityLevel > 0 && cell.isCurrentMonth -> AppPalette.onSurface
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
    // 副行优先级（对齐旧版）：补班（名称>「班」）> 法定假（名称>「休」）>
    // 节气 > 农历全文（不截 3 字）。
    val subText = when {
        cell.kind == DayKind.workday -> cell.holidayName ?: "班"
        cell.kind == DayKind.holiday -> cell.holidayName ?: "休"
        cell.solarTerm.isNotEmpty() -> cell.solarTerm
        else -> cell.lunarLabel
    }
    val subColor = when {
        cell.kind == DayKind.holiday -> AppPalette.l2Accent
        cell.kind == DayKind.workday -> AppPalette.l1Info
        else -> AppPalette.onSurfaceVariant.copy(alpha = alpha)
    }

    Column(
        modifier = modifier
            .semantics {
                // 读屏摘要：日期 + 休/班/节气 + 今天/选中态 + 密度档（§6 双通道之外的语义通道；
                // 密度点行纯视觉，读屏通道在此补齐第二通道）。
                contentDescription = buildList {
                    add("${cell.date.substring(5, 7).toIntOrNull() ?: 1}月${cell.dayOfMonth}日")
                    if (badgeText.isNotEmpty()) add(badgeText)
                    if (isToday) add("今天")
                    if (selected) add("已选中")
                    if (densityLevel > 0) add("日程密度 $densityLevel 档")
                }.joinToString("，")
            }
            .clickable(
                onClickLabel = "查看日程",
                role = Role.Button,
            ) { onClick() }
            .padding(vertical = AppDimens.space4),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.height(AppDimens.space14),
        ) {
            if (cell.dayOfMonth == 1 && showMonthBadge) {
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
                .size(AppDimens.space32)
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
                horizontalArrangement = Arrangement.spacedBy(AppDimens.space2),
                modifier = Modifier.padding(top = AppDimens.space1),
            ) {
                for (i in 0 until densityLevel.coerceIn(1, 3)) {
                    Box(
                        Modifier
                            .size(AppDimens.space4)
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
    // 无卡内标题：面板把手行已带日期，标题是重复层（用户口径：直接显示内容）。
    SectionCard(title = null) {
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
    /** 空态重试：空态与「读取失败呈空态」不可辨，给一条主动重拉通道（对齐 Dart 基线）。 */
    onRetry: () -> Unit = {},
) {
    // 点按展开完整描述的条目索引（null = 全收起；对齐 Dart _expandedIndex 口径）。
    var expandedIndex by remember { mutableStateOf<Int?>(null) }
    // 无卡内标题：面板上下文已自明，标题层删除（用户口径）。
    SectionCard(title = null) {
        when {
            loading -> LoadingLine()
            view == null -> {
                EmptyState("点选日期查看事件、重要标记与子源告警")
                Spacer(Modifier.height(AppDimens.space4))
                TextButton(onClick = onRetry) { Text("重新读取", color = AppPalette.l1Info) }
            }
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
                    Spacer(Modifier.height(AppDimens.space4))
                    // 空态与「读取失败呈空态」不可辨——重试补一条主动重拉通道
                    // （读取成功再点也只是幂等重查，对齐 Dart 基线）。
                    TextButton(onClick = onRetry) { Text("重新读取", color = AppPalette.l1Info) }
                }
                // 隐私口径（对齐 Dart 基线）：只展示事件标题/时间/来源/描述，
                // 不含地点等敏感字段。
                view.events.forEachIndexed { index, event ->
                    val expanded = expandedIndex == index
                    val desc = event.description
                    val expandable = desc != null && desc.isNotEmpty()
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (expandable) {
                                    Modifier.clickable { expandedIndex = if (expanded) null else index }
                                } else {
                                    Modifier
                                },
                            )
                            .padding(vertical = AppDimens.space4),
                    ) {
                        Column(Modifier.width(AppDimens.space52)) {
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
                            Text(
                                event.title,
                                style = AppType.listItem,
                                color = AppPalette.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (expandable) {
                                Text(
                                    desc ?: "",
                                    style = AppType.micro,
                                    color = AppPalette.textMuted,
                                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                                    overflow = if (expanded) TextOverflow.Visible else TextOverflow.Ellipsis,
                                )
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
                // U12a：脱敏说明降级为面板内一行——事件仅展示标题/时间/来源，
                // 敏感字段（电话/邮箱/住址）按「日程敏感字段过滤」设置脱敏，不在此透露。
                Text(
                    "事件仅展示标题/时间/来源；敏感字段按设置脱敏",
                    style = AppType.micro,
                    color = AppPalette.textMuted,
                )
            }
        }
    }
}
