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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.goodhub.goodtools.core.calendar.CalendarErr
import com.goodhub.goodtools.core.ports.CalendarPort
import com.goodhub.goodtools.core.ports.CalendarSnapshotPort
import com.goodhub.goodtools.core.ports.CalendarSnapshotView
import com.goodhub.goodtools.core.ports.DayDensityView
import com.goodhub.goodtools.core.ports.DayFacts
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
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
    var panelExpanded by remember { mutableStateOf(false) }
    var panelFull by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var snapshot by remember { mutableStateOf<CalendarSnapshotView?>(null) }
    var snapshotLoading by remember { mutableStateOf(false) }

    // 逐日密度缓存：月键 "YYYY-MM" → 逐日；年键 "Y:YYYY" → 逐日（年页一次拉整年）。
    val densityCache = remember { mutableStateMapOf<String, Map<String, DayDensityView>>() }

    // 三档条带各持一份滚动状态：切层互不干扰，回层可归位到当前年/月。
    val monthList = rememberLazyListState(initialFirstVisibleItemIndex = CalIndexMath.centerItem(today))
    val yearList = rememberLazyListState(initialFirstVisibleItemIndex = CalIndexMath.SPAN_YEARS)
    val yearGridList = rememberLazyListState(initialFirstVisibleItemIndex = CalIndexMath.YEAR_BLOCK_COUNT / 2)
    val haptics = LocalHapticFeedback.current
    val screenScope = rememberCoroutineScope()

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
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) // 跨月落定触感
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
        panelExpanded = false // 切档/缩放清选中时面板一并收起，不留空壳。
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
                // 日期守卫（对齐旧版 _eventsDate）：慢的旧日响应不得覆盖新选中日快照。
                if (selectedDate != date) return@post
                snapshot = result
                snapshotLoading = false
            }
        }.start()
    }

    // 「今天」归位：滑行回今天的槽位（todayTick 由按钮触发，带惯性不瞬跳）。
    LaunchedEffect(todayTick) {
        if (todayTick > 0) monthList.animateScrollToItem(CalIndexMath.centerItem(today))
    }

    fun goToday() {
        year = today.year
        month = today.monthValue
        mode = CalZoomMode.month
        // 归位 = 选中今天（不清空）；面板本就开着才刷新为今天事件，关着保持关着。
        selectedDate = today.toString()
        if (panelExpanded) loadSnapshot(today.toString())
        todayTick++
    }

    // 进页即主动探测权限（对齐旧版 GuidanceCard），不依赖用户先点日格才暴露失败；
    // 授权返回（ON_RESUME）自动重拉密度与当日快照（对齐旧版 lifecycle resumed 重读口径）。
    var calendarGranted by remember {
        mutableStateOf(
            context.checkSelfPermission(Manifest.permission.READ_CALENDAR) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                val granted = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) ==
                    PackageManager.PERMISSION_GRANTED
                if (granted != calendarGranted) {
                    calendarGranted = granted
                    if (granted) {
                        densityCache.clear()
                        selectedDate?.let { loadSnapshot(it) }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val permissionDenied = !calendarGranted ||
        snapshot?.errorCode == CalendarErr.permissionDenied ||
        snapshot?.warnings?.any { it.contains(CalendarErr.permissionDenied) } == true
    val warnings = snapshot?.warnings.orEmpty()

    val facts: DayFacts? = selectedDate?.let { port.dayFacts(it) }

    // 根布局满屏：条带经 weight 独占页头以下全部空间；日程面板为底部浮层
    // （对齐旧版 _EventPanel 覆盖语义），不挤占条带。
    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
    ) {
        PageHeader(
            showMenu = !showBack,
            title = when (mode) {
                CalZoomMode.month -> "$year 年 $month 月"
                else -> "$year 年"
            },
            subtitle = null,
            showBack = showBack,
            animatedTitle = true,
            actions = {
                IconButton(onClick = { showDatePicker = true }) {
                    Icon(Icons.Filled.DateRange, contentDescription = "跳转到指定日期", tint = AppPalette.onSurfaceVariant)
                }
                // 视图切换（用户回补）：点按循环 月→年→年份块→月；甩出/缩进手势仍为主通道。
                IconButton(onClick = {
                    mode = when (mode) {
                        CalZoomMode.month -> CalZoomMode.year
                        CalZoomMode.year -> CalZoomMode.yearGrid
                        CalZoomMode.yearGrid -> CalZoomMode.year
                    }
                    resetSelection()
                }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "切换视图", tint = AppPalette.onSurfaceVariant)
                }
                TextButton(onClick = {
                    year = today.year
                    month = today.monthValue
                    mode = CalZoomMode.month
                    goToday()
                }) { Text("今天", color = AppPalette.l1Info) }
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

        // 档位切换兜底已缩为页头 ZoomOutMap 图标（原全宽切换钮占面积，删）。


        // 告警行恒占位，避免 warnings 出现/消失时网格重排（lessons: 固定表头形态下数据页须纯无头）。
        Text(
            warnings.joinToString("；"),
            style = AppType.micro,
            color = AppPalette.l2Warn,
            minLines = 1,
            modifier = Modifier.padding(horizontal = AppDimens.space8),
        )

        WeekdayHeader()

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        when (mode) {
            CalZoomMode.month -> MonthBand(
                port = port,
                today = today,
                listState = monthList,
                densities = { y, m -> densitiesOfMonth(y, m) },
                selectedDate = selectedDate,
                onDayClick = { date ->
                    selectedDate = date
                    panelExpanded = true
                    loadSnapshot(date)
                },
                onZoomOut = {
                    mode = CalZoomMode.year
                    resetSelection()
                },
                settledYear = year,
                settledMonth = month,
            )
            CalZoomMode.year -> YearBand(
                port = port,
                today = today,
                listState = yearList,
                densities = { y -> densitiesOfYear(y) },
                selectedDate = selectedDate,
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
        }

        // 底部常驻手势提示行已删（用户口径：多余描述占面积）；手势口径以「用即所学」承载。
    }
    // 日程面板：根布局底部浮层（不挤占条带），点日格 → 半屏起步四档吸附
    // （peek/半屏/近全屏/全屏），点把手/下甩关闭（对齐旧版 _EventPanel 口径）。
    if (panelExpanded) {
        val date = selectedDate
        val currentFacts = facts
        CalendarSheetPanel(
            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
            date = date,
            visible = panelExpanded,
            full = panelFull,
            onFullChange = { panelFull = it },
            onClose = { panelExpanded = false },
        ) {
            if (date != null && currentFacts != null) {
                DayFactsCard(date, currentFacts)
            }
            CalendarSnapshotCard(
                view = snapshot,
                loading = snapshotLoading,
                onAuthorize = { openAppSettings(context) },
                onRetry = { selectedDate?.let { loadSnapshot(it) } },
            )
        }
    }
    // 右下「全屏/半屏」FAB 已删（用户口径）：升降档全靠把手拖拽 + 滚动接力手势。
    // L4 跳转到指定日期：远日期直达（甩出→年份块→点年→点月四级导航的等价可见控件）。
    if (showDatePicker) {
        val pickerState = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val millis = pickerState.selectedDateMillis
                    if (millis != null) {
                        val d = java.time.Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
                        val ds = d.toString()
                        selectedDate = ds
                        panelExpanded = true
                        panelFull = false
                        loadSnapshot(ds)
                        screenScope.launch {
                            monthList.animateScrollToItem(
                                CalIndexMath.flatMonth(d.year, d.monthValue) - CalIndexMath.baseFlat(today),
                            )
                        }
                    }
                    showDatePicker = false
                }) { Text("跳转") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("取消") } },
        ) { DatePicker(state = pickerState) }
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
    /** 当前落定月：其分隔签与页头标题重复，不渲染（跨月滚动时其余锚点保留）。 */
    settledYear: Int,
    settledMonth: Int,
) {
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxSize()
            .nestedScroll(zoomOutConnection(onZoomOut)),
        userScrollEnabled = true,
    ) {
        items(CalIndexMath.MONTH_ITEM_COUNT) { index ->
            val (y, m) = CalIndexMath.yearMonthOfItem(index, today)
            val cells = remember(y, m) { port.monthGrid(y, m) }
            val dayDensities = densities(y, m)
            // 分隔签出现时抑制该月块内日格的「N月」小标：头部与小标贴在一起重复显示（用户口径）。
            val showSeparator = y != settledYear || m != settledMonth
            Column(modifier = Modifier.fillMaxWidth()) {
                // 月份分隔签：跨月滚动时的月份锚点（对齐 Dart 月份头）；
                // 落定月与页头标题同字，去重不渲染。
                if (showSeparator) {
                    Text(
                        "$y 年 $m 月",
                        style = AppType.micro,
                        color = AppPalette.textMuted,
                        modifier = Modifier.padding(horizontal = AppDimens.space8, vertical = AppDimens.space4),
                    )
                }
                for (row in 0 until 6) {
                    // 跨月周归属多数裁定：本月天数 <4 的周由邻居月块渲染一次，
                    // 否则相邻两块各画一行同内容（月末行与下月首行重叠）。
                    val rowCells = (0 until 7).map { cells.getOrNull(row * 7 + it) }
                    val inMonth = rowCells.count { it != null && it.date.startsWith("%04d-%02d-".format(y, m)) }
                    if (inMonth < 4) continue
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
                                    showMonthBadge = !showSeparator,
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
    port: CalendarPort,
    today: LocalDate,
    listState: androidx.compose.foundation.lazy.LazyListState,
    densities: (Int) -> Map<String, DayDensityView>,
    selectedDate: String?,
    onMonthClick: (Int, Int) -> Unit,
    onZoomOut: () -> Unit,
) {
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxSize()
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
                            val cells = remember(y, m) { port.monthGrid(y, m) }
                            // 周末日期集（一次性算好，格内只查集合）。
                            val weekendDates = remember(y, m) {
                                buildSet {
                                    var d = LocalDate.of(y, m, 1)
                                    while (d.monthValue == m) {
                                        if (d.dayOfWeek == java.time.DayOfWeek.SATURDAY ||
                                            d.dayOfWeek == java.time.DayOfWeek.SUNDAY
                                        ) add(d.toString())
                                        d = d.plusDays(1)
                                    }
                                }
                            }
                            val isCurrent = y == today.year && m == today.monthValue
                            Box(
                                contentAlignment = Alignment.TopCenter,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(84.dp)
                                    .border(
                                        AppDimens.borderWidth,
                                        if (isCurrent) AppPalette.l1Info else AppPalette.hairline,
                                        RoundedCornerShape(AppDimens.radiusSm),
                                    )
                                    .clickable { onMonthClick(y, m) },
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        if (m == 1) "1月（$y）" else "${m}月",
                                        style = AppType.micro,
                                        color = if (isCurrent) AppPalette.l1Info else AppPalette.onSurface,
                                    )
                                    for (r in 0 until 6) {
                                        Row(modifier = Modifier.fillMaxWidth()) {
                                            for (c in 0 until 7) {
                                                val cell = cells.getOrNull(r * 7 + c)
                                                val date = cell?.date
                                                Text(
                                                    cell?.dayOfMonth?.toString() ?: "",
                                                    fontSize = 7.sp,
                                                    lineHeight = 8.sp,
                                                    textAlign = TextAlign.Center,
                                                    color = when {
                                                        date == selectedDate || date == today.toString() -> AppPalette.l1Info
                                                        date in weekendDates -> AppPalette.textMuted
                                                        cell?.isCurrentMonth == false -> AppPalette.textMuted.copy(alpha = 0.6f)
                                                        else -> AppPalette.onSurface
                                                    },
                                                    modifier = Modifier.weight(1f),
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
            .fillMaxSize(),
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

/** 减速缓动（对齐 ui-design.md「禁 Spring」口径；AppComponents 内同名件为 private，此处复刻）。 */
private val CalEaseOut = CubicBezierEasing(0f, 0f, 0.2f, 1f)

/** 把手行日期标签：M月D日 周X（对齐旧版 _EventPanel 把手行）。 */
private fun handleDateLabel(date: String?): String {
    val d = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return ""
    val week = d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.CHINESE)
    return "${d.monthValue}月${d.dayOfMonth}日 $week"
}

/**
 * 当日只读快照面板（对齐旧版 _EventPanel 四档吸附）：peek 200dp / 半屏 0.5 /
 * 近全屏 0.85 / 全屏（视口高−180dp）。把手行 = 抓手 + 日期文字 + 热区 44dp，
 * 点把手 = 直接关闭（旧版拍板口径）；拖拽松手：下甩过速度阈值或拉到 peek 以下
 * 过位移阈值即关闭，否则吸附最近档。展开时由外部「全屏/半屏」钮升降档。
 * UNCERTAIN: [2026-11-10] 滚动接力链（列表顶下拉降档/内容不足上推升档）未实现，
 *   待后续补；关闭为直接收起，无滑出动画（差异清单 L3 部分项）。
 */
@Composable
private fun CalendarSheetPanel(
    modifier: Modifier = Modifier,
    date: String?,
    visible: Boolean,
    full: Boolean,
    onFullChange: (Boolean) -> Unit,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!visible) return
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    val peek = 200.dp
    val half = screenH * 0.5f
    val fullH = screenH - 180.dp
    // near 档须低于 fullH（screenH-180dp），否则档位表无序：吸附会选到超上限的档、
    // 拖拽 clamp 与目标档互相矛盾（真机 800dp 屏上 near=680 > fullH=620 复现）。
    val near = minOf(screenH * 0.85f, fullH - 60.dp)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val scope = rememberCoroutineScope()
    val height = remember { Animatable(half.value) } // 单位：dp 数值（Animatable 仅支持 Float）
    var dragBasePx by remember { mutableStateOf<Float?>(null) }

    // 点日格展开：半屏起步（旧版 _initPanelHOnce 口径——首屏可读）。
    LaunchedEffect(date) {
        if (date != null && !full && height.value < half.value) {
            height.animateTo(half.value, tween(180, easing = CalEaseOut))
        }
    }
    // 全屏/半屏升降档（外部钮触发）。
    LaunchedEffect(full) {
        val target = (if (full) fullH else half).value
        if (abs(height.value - target) > 1f) {
            height.animateTo(target, tween(180, easing = CalEaseOut))
        }
    }

    // 滚动接力（nestedScroll）：长内容上滑到顶继续上滑 → 面板自动升全屏；
    // 内容到底继续下滑 → 面板自动降档，低于 peek 关闭。三档手势语义完整，
    // 显式「✕ 关闭」与「全屏/半屏」钮不再需要（用户口径：去按钮靠手势）。
    val scrollRelay = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPreScroll(
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                val dy = available.y
                // 手指上滑（dy<0）且未全屏：面板先升，消费这段手势，升满后余量给内容滚动。
                if (dy < 0 && height.value < fullH.value) {
                    val remain = fullH.value - height.value
                    val takeDp = minOf(remain, -dy / density.density)
                    scope.launch { height.snapTo(height.value + takeDp) }
                    return androidx.compose.ui.geometry.Offset(0f, -takeDp * density.density)
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }

            override fun onPostScroll(
                consumed: androidx.compose.ui.geometry.Offset,
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                val dy = available.y
                // 内容已到底仍下滑：面板降档跟随；低于 peek 阈值即关闭。
                if (dy > 0) {
                    val next = height.value - dy / density.density
                    if (next <= peek.value - 24f) {
                        onFullChange(false)
                        onClose()
                    } else {
                        scope.launch { height.snapTo(next.coerceAtLeast(peek.value)) }
                    }
                    return androidx.compose.ui.geometry.Offset(0f, dy)
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(height.value.dp),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        color = AppPalette.surface,
        shadowElevation = 8.dp,
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    // 把手行点按 = 关闭（旧版拍板口径恢复）；拖拽仍走三档吸附。
                    .clickable(onClick = onClose)
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { delta ->
                            val base = dragBasePx ?: return@rememberDraggableState
                            val peekPx = with(density) { peek.toPx() }
                            val fullPx = with(density) { fullH.toPx() }
                            val h = (base - delta).coerceIn(peekPx, fullPx)
                            scope.launch { height.snapTo(with(density) { h.toDp().value }) }
                        },
                        onDragStarted = { dragBasePx = with(density) { height.value.dp.toPx() } },
                        onDragStopped = { velocity ->
                            dragBasePx = null
                            val h = height.value
                            if (velocity > 300f || h < peek.value - 48f) {
                                onFullChange(false)
                                onClose()
                            } else {
                                val target = listOf(peek, half, near, fullH)
                                    .minBy { abs(it.value - h) }
                                onFullChange(target >= fullH - 1.dp)
                                scope.launch { height.animateTo(target.value, tween(180, easing = CalEaseOut)) }
                            }
                        },
                    ),
            ) {
                Spacer(Modifier.width(16.dp))
                Box(
                    Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .background(AppPalette.textMuted.copy(alpha = 0.5f), RoundedCornerShape(2.dp)),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    handleDateLabel(date),
                    style = AppType.compact,
                    color = AppPalette.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .nestedScroll(scrollRelay)
                    .padding(horizontal = AppDimens.space16, vertical = AppDimens.space8),
            ) {
                content()
            }
        }
    }
}
