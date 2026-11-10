// 日历子页：三级同构无限滚动（月 → 年 → 年份块，逐级放大）+ 当日只读快照。
// 对齐 lib/ui/calendar_page.dart：纵滑自由滚动（不吸附月边界，跨过半页落定）、
// 密度点（事件+标记逐日计数）、甩出放大（动量阈值切到更粗层）、点按缩进、
// 「今天」归位、权限引导卡。写路径归系统日历与 Agent W 档，本页只读。
// 索引换算与落定判定为纯函数（CalIndexMath），JVM 单测覆盖。
// 数据全部来自 :core 类型化端口（CalendarPort / CalendarSnapshotPort），零平台源直连。
package com.goodhub.goodtools

import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.goodhub.goodtools.core.calendar.CalendarErr
import com.goodhub.goodtools.core.ports.CalendarPort
import com.goodhub.goodtools.core.ports.CalendarSnapshotPort
import com.goodhub.goodtools.core.ports.CalendarSnapshotView
import com.goodhub.goodtools.core.ports.DayDensityView
import com.goodhub.goodtools.core.ports.DayFacts
import java.time.LocalDate
import kotlin.math.abs

private const val TAG = "CalendarScreen"

/** 视图模式：月条带（最细）/ 年条带 / 年份块条带（最粗）。 */
private enum class CalZoomMode { month, year, yearGrid }

/** 「甩出放大」动量阈值（px/s）：投影动量超过即切到更粗层，低于则正常惯性滑行。 */
private const val ZOOM_FLING_VELOCITY = 3500f

/** 月格密度档位映射：0 日 → 无点；1-2 日 → 1 点；3-4 → 2 点；5+ → 3 点（封顶）。 */
private fun densityLevelOf(total: Int): Int = when {
    total <= 0 -> 0
    total <= 2 -> 1
    total <= 4 -> 2
    else -> 3
}

@Composable
fun CalendarScreen(
    port: CalendarPort,
    snapshotPort: CalendarSnapshotPort,
    onBack: () -> Unit,
    showBack: Boolean = true,
    onMessage: (String) -> Unit = {},
) {
    val today = remember { LocalDate.now() }
    val main = remember { Handler(Looper.getMainLooper()) }
    val context = LocalContext.current
    val nav = LocalShellNav.current

    var mode by remember { mutableStateOf(CalZoomMode.month) }
    var todayTick by remember { mutableStateOf(0) }
    var year by remember { mutableStateOf(today.year) }
    var month by remember { mutableStateOf(today.monthValue) }
    var selectedDate by remember { mutableStateOf<String?>(null) }
    var snapshot by remember { mutableStateOf<CalendarSnapshotView?>(null) }
    var snapshotLoading by remember { mutableStateOf(false) }

    // 逐日密度缓存：月键 "YYYY-MM" → 逐日；年键 "Y:YYYY" → 逐日（年页一次拉整年）。
    val densityCache = remember { mutableStateMapOf<String, Map<String, DayDensityView>>() }

    // 三档条带各持一份滚动状态：切层互不干扰，回层可归位到当前年/月。
    val monthList = rememberLazyListState(initialFirstVisibleItemIndex = CalIndexMath.centerItem(today))
    val yearList = rememberLazyListState(initialFirstVisibleItemIndex = CalIndexMath.SPAN_YEARS)
    val yearGridList = rememberLazyListState(initialFirstVisibleItemIndex = CalIndexMath.YEAR_BLOCK_COUNT / 2)

    // 月条带落定侦测：首可见格过半页即落定新月（自由滚动不吸附，对齐 Dart 口径）。
    LaunchedEffect(monthList) {
        snapshotFlow {
            val first = monthList.layoutInfo.visibleItemsInfo.firstOrNull()
            if (first == null || first.size <= 0) {
                monthList.firstVisibleItemIndex to 0.0
            } else {
                monthList.firstVisibleItemIndex to (-first.offset.toDouble() / first.size)
            }
        }.collect { (index, fraction) ->
            val (y, m) = CalIndexMath.yearMonthOfItem(index + CalIndexMath.settleShift(fraction), today)
            if (y != year || m != month) {
                year = y
                month = m
            }
        }
    }

    // 年条带落定侦测：跨过半年即切换当前年。
    LaunchedEffect(yearList) {
        snapshotFlow {
            val first = yearList.layoutInfo.visibleItemsInfo.firstOrNull()
            if (first == null || first.size <= 0) {
                yearList.firstVisibleItemIndex to 0.0
            } else {
                yearList.firstVisibleItemIndex to (-first.offset.toDouble() / first.size)
            }
        }.collect { (index, fraction) ->
            val settled = index + if (fraction > 0.5) 1 else 0
            val y = today.year - CalIndexMath.SPAN_YEARS + settled
            if (y != year) year = y
        }
    }

    // 密度加载：月页拉当月、年页拉整年；后台线程读端口，主线程入库（fail-closed 空表）。
    LaunchedEffect(year, month, mode) {
        val monthKey = "%04d-%02d".format(year, month)
        val yearKey = "Y:$year"
        val keys = when (mode) {
            CalZoomMode.month -> listOf(monthKey)
            CalZoomMode.year, CalZoomMode.yearGrid -> listOf(monthKey, yearKey)
        }
        val missing = keys.filter { it !in densityCache }
        if (missing.isEmpty()) return@LaunchedEffect
        Thread {
            for (key in missing) {
                val (start, end) = if (key.startsWith("Y:")) {
                    LocalDate.of(key.substring(2).toInt(), 1, 1)
                } else {
                    LocalDate.parse("$key-01")
                }!!.let { d ->
                    if (d.dayOfMonth == 1 && d.monthValue == 1) {
                        d.toString() to LocalDate.of(d.year, 12, 31).toString()
                    } else {
                        d.toString() to d.withDayOfMonth(d.lengthOfMonth()).toString()
                    }
                }
                val loaded = try {
                    snapshotPort.density(start, end).associateBy { it.date }
                } catch (e: Exception) {
                    Log.w(TAG, "密度读取失败（空表呈现）: ${e.message}")
                    emptyMap()
                }
                main.post {
                    if (!densityCache.containsKey(key)) densityCache[key] = loaded
                }
            }
        }.start()
    }

    fun densitiesOfMonth(y: Int, m: Int): Map<String, DayDensityView> =
        densityCache["%04d-%02d".format(y, m)] ?: emptyMap()

    fun densitiesOfYear(y: Int): Map<String, DayDensityView> =
        densityCache["Y:$y"] ?: densitiesOfMonth(y, 12).filterKeys { it.startsWith("$y-") }

    fun resetSelection() {
        selectedDate = null
        snapshot = null
        snapshotLoading = false
    }

    fun loadSnapshot(date: String) {
        snapshotLoading = true
        Thread {
            // 异常转类型化失败快照并留日志，fail-visible 非静默降级。
            val result = try {
                snapshotPort.snapshot(date)
            } catch (e: Exception) {
                Log.w(TAG, "当日快照读取异常: ${e.message}")
                CalendarSnapshotView(
                    date = date,
                    errorCode = "ERR_CALENDAR_SNAPSHOT_FAILED",
                    message = e.message,
                )
            }
            main.post {
                snapshot = result
                snapshotLoading = false
            }
        }.start()
    }

    // 「今天」归位：把月条带滑回今天的槽位（todayTick 由按钮触发）。
    LaunchedEffect(todayTick) {
        if (todayTick > 0) monthList.scrollToItem(CalIndexMath.centerItem(today))
    }

    fun goToday() {
        year = today.year
        month = today.monthValue
        mode = CalZoomMode.month
        resetSelection()
        todayTick++ // 触发条带归位滚动（LaunchedEffect 消费，不瞬移状态）。
    }

    // 进页即主动探测权限（对齐旧版 GuidanceCard），不依赖用户先点日格才暴露失败。
    val calendarGranted = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) ==
        PackageManager.PERMISSION_GRANTED
    val permissionDenied = !calendarGranted ||
        snapshot?.errorCode == CalendarErr.permissionDenied ||
        snapshot?.warnings?.any { it.contains(CalendarErr.permissionDenied) } == true
    val warnings = snapshot?.warnings.orEmpty()

    val facts: DayFacts? = selectedDate?.let { port.dayFacts(it) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
    ) {
        PageHeader(
            title = when (mode) {
                CalZoomMode.month -> "$year 年 $month 月"
                else -> "$year 年"
            },
            subtitle = "农历 / 节气 / 法定休班 · 当日事件只读 · 纵滑无限滚动",
            showBack = showBack,
            actions = {
                TextButton(onClick = {
                    year = today.year
                    month = today.monthValue
                    mode = CalZoomMode.month
                    resetSelection()
                    // 归位滚动：以今天的槽位为目标（带惯性滑行手感，不瞬移）。
                }) { Text("今天", color = AppPalette.l1Info) }
                TextButton(onClick = nav.openSettings) { Text("设置", color = AppPalette.textMuted) }
            },
        )

        if (permissionDenied) {
            GuidanceCard(
                message = "无法读取系统日历：未授予日历权限",
                detail = "日历视图需要系统日历读取权限；授予后即可查看日程（农历 / 节假日仍离线可见）",
                actionLabel = "去授权",
                onAction = { openAppSettings(context) },
            )
        }

        // 档位切换双通道：手势（甩出放大 / 点按缩进）+ 等价可见控件（标题点按）。
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                when (mode) {
                    CalZoomMode.month -> "$month 月"
                    CalZoomMode.year -> "年条带"
                    CalZoomMode.yearGrid -> "年份块"
                },
                style = AppType.titleSmall,
                color = AppPalette.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .clickable {
                        mode = when (mode) {
                            CalZoomMode.month -> CalZoomMode.year
                            CalZoomMode.year -> CalZoomMode.yearGrid
                            CalZoomMode.yearGrid -> CalZoomMode.year
                        }
                        resetSelection()
                    },
                textAlign = TextAlign.Center,
            )
        }

        // 告警行恒占位，避免 warnings 出现/消失时网格重排（lessons: 固定表头形态下数据页须纯无头）。
        Text(
            warnings.joinToString("；"),
            style = AppType.micro,
            color = AppPalette.l2Warn,
            minLines = 1,
            modifier = Modifier.padding(horizontal = AppDimens.space8),
        )

        WeekdayHeader()

        when (mode) {
            CalZoomMode.month -> MonthBand(
                port = port,
                today = today,
                listState = monthList,
                densities = { y, m -> densitiesOfMonth(y, m) },
                selectedDate = selectedDate,
                onDayClick = { date ->
                    selectedDate = date
                    loadSnapshot(date)
                },
                onZoomOut = {
                    mode = CalZoomMode.year
                    resetSelection()
                },
            )
            CalZoomMode.year -> YearBand(
                today = today,
                listState = yearList,
                densities = { y -> densitiesOfYear(y) },
                onMonthClick = { y, m ->
                    year = y
                    month = m
                    mode = CalZoomMode.month
                    resetSelection()
                },
                onZoomOut = { mode = CalZoomMode.yearGrid },
            )
            CalZoomMode.yearGrid -> YearGridBand(
                today = today,
                listState = yearGridList,
                onYearClick = { y ->
                    year = y
                    mode = CalZoomMode.year
                    resetSelection()
                },
            )
        }

        val date = selectedDate
        val currentFacts = facts
        if (date != null && currentFacts != null) {
            DayFactsCard(date, currentFacts)
        }
        CalendarSnapshotCard(
            view = snapshot,
            loading = snapshotLoading,
            onAuthorize = { openAppSettings(context) },
        )
        if (snapshot != null && !permissionDenied && warnings.isEmpty()) {
            Text(
                "纵滑无限滚动 · 甩出放大到年/年份块 · 点按缩进 · 点日格查看当日快照",
                style = AppType.micro,
                color = AppPalette.textMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 星期表头（周一起始，中文单字），三档条带共用固定顶栏。 */
@Composable
private fun WeekdayHeader() {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = AppDimens.space4)) {
        for (label in listOf("一", "二", "三", "四", "五", "六", "日")) {
            Text(
                label,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = AppType.micro,
                color = AppPalette.textMuted,
            )
        }
    }
}

/** 甩出放大手势连接：纵向动量超阈值即切到更粗层（可见控件为等价通道）。 */
private fun zoomOutConnection(onZoomOut: () -> Unit): NestedScrollConnection =
    object : NestedScrollConnection {
        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            if (abs(available.y) > ZOOM_FLING_VELOCITY) onZoomOut()
            return available
        }
    }

/** 月条带：±100 年无限纵滑自由滚动（不吸附月边界），42 格月网格 + 密度点。 */
@Composable
private fun MonthBand(
    port: CalendarPort,
    today: LocalDate,
    listState: androidx.compose.foundation.lazy.LazyListState,
    densities: (Int, Int) -> Map<String, DayDensityView>,
    selectedDate: String?,
    onDayClick: (String) -> Unit,
    onZoomOut: () -> Unit,
) {
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .height(340.dp)
            .nestedScroll(zoomOutConnection(onZoomOut)),
        userScrollEnabled = true,
    ) {
        items(CalIndexMath.MONTH_ITEM_COUNT) { index ->
            val (y, m) = CalIndexMath.yearMonthOfItem(index, today)
            val cells = remember(y, m) { port.monthGrid(y, m) }
            val dayDensities = densities(y, m)
            Column(modifier = Modifier.fillMaxWidth()) {
                // 月份分隔签：跨月滚动时的月份锚点（对齐 Dart 月份头）。
                Text(
                    "$y 年 $m 月",
                    style = AppType.micro,
                    color = AppPalette.textMuted,
                    modifier = Modifier.padding(horizontal = AppDimens.space8, vertical = AppDimens.space4),
                )
                for (row in 0 until 6) {
                    Row(Modifier.fillMaxWidth()) {
                        for (col in 0 until 7) {
                            val cell = cells.getOrNull(row * 7 + col)
                            if (cell != null) {
                                val total = dayDensities[cell.date]?.total ?: 0
                                DayCellView(
                                    cell = cell,
                                    selected = selectedDate == cell.date,
                                    isToday = cell.date == today.toString(),
                                    onClick = { onDayClick(cell.date) },
                                    densityLevel = densityLevelOf(total),
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 年条带：一年一项（12 迷你月），甩出放大到年份块、点迷你月缩进回月档。 */
@Composable
private fun YearBand(
    today: LocalDate,
    listState: androidx.compose.foundation.lazy.LazyListState,
    densities: (Int) -> Map<String, DayDensityView>,
    onMonthClick: (Int, Int) -> Unit,
    onZoomOut: () -> Unit,
) {
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .height(280.dp)
            .nestedScroll(zoomOutConnection(onZoomOut)),
    ) {
        items(CalIndexMath.MONTH_ITEM_COUNT) { index ->
            val y = today.year - CalIndexMath.SPAN_YEARS + index
            val dayDensities = densities(y)
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = AppDimens.space4)) {
                Text(
                    "$y",
                    style = AppType.titleSmall,
                    color = if (y == today.year) AppPalette.l1Info else AppPalette.onSurface,
                    modifier = Modifier.padding(horizontal = AppDimens.space8),
                )
                for (row in 0 until 4) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(AppDimens.space4),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = AppDimens.space4),
                    ) {
                        for (col in 0 until 3) {
                            val m = row * 3 + col + 1
                            val busyDays = (1..LocalDate.of(y, m, 1).lengthOfMonth())
                                .count { d -> (dayDensities["%04d-%02d-%02d".format(y, m, d)]?.total ?: 0) > 0 }
                            val isCurrent = y == today.year && m == today.monthValue
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .border(
                                        AppDimens.borderWidth,
                                        if (isCurrent) AppPalette.l1Info else AppPalette.hairline,
                                        RoundedCornerShape(AppDimens.radiusSm),
                                    )
                                    .clickable { onMonthClick(y, m) },
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        "${m}月",
                                        style = AppType.micro,
                                        color = if (isCurrent) AppPalette.l1Info else AppPalette.onSurface,
                                    )
                                    if (busyDays > 0) {
                                        Text(
                                            "$busyDays 天",
                                            style = AppType.micro,
                                            color = AppPalette.l2Accent,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 年份块条带：12 年/块（4×3 数字阵），点年份缩进回年档；最粗层无甩出。 */
@Composable
private fun YearGridBand(
    today: LocalDate,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onYearClick: (Int) -> Unit,
) {
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .height(280.dp),
    ) {
        items(CalIndexMath.YEAR_BLOCK_COUNT) { index ->
            val startYear = CalIndexMath.blockStartYear(index, today)
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = AppDimens.space4)) {
                Text(
                    "$startYear – ${startYear + CalIndexMath.BLOCK_YEARS - 1}",
                    style = AppType.micro,
                    color = AppPalette.textMuted,
                    modifier = Modifier.padding(horizontal = AppDimens.space8),
                )
                for (row in 0 until 4) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(AppDimens.space4),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = AppDimens.space4),
                    ) {
                        for (col in 0 until 3) {
                            val y = CalIndexMath.blockYearAt(startYear, row, col)
                            val isCurrent = y == today.year
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp)
                                    .border(
                                        AppDimens.borderWidth,
                                        if (isCurrent) AppPalette.l1Info else AppPalette.hairline,
                                        RoundedCornerShape(AppDimens.radiusSm),
                                    )
                                    .clickable { onYearClick(y) },
                            ) {
                                Text(
                                    "$y",
                                    style = AppType.titleSmall,
                                    color = if (isCurrent) AppPalette.l1Info else AppPalette.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
