// 日历子页：三级同构无限滚动（月 → 年 → 年份块，逐级放大）+ 当日只读快照。
// 对齐 lib/ui/calendar_page.dart：纵滑自由滚动（不吸附月边界，跨过半页落定）、
// 密度点（事件+标记逐日计数）、甩出放大（动量阈值切到更粗层）、点按缩进、
// 「今天」归位、权限引导卡。写路径归系统日历与 Agent W 档，本页只读。
// 索引换算与落定判定为纯函数（CalIndexMath），JVM 单测覆盖。
// 数据全部来自 :core 类型化端口（CalendarPort / CalendarSnapshotPort），零平台源直连。
package com.goodhub.goodtools

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.goodhub.goodtools.ui.primitives.PanelSurface
import com.goodhub.goodtools.core.calendar.CalendarErr
import com.goodhub.goodtools.core.ports.CalendarDayCell
import com.goodhub.goodtools.core.ports.CalendarPort
import com.goodhub.goodtools.core.ports.CalendarSnapshotPort
import com.goodhub.goodtools.core.ports.CalendarSnapshotView
import com.goodhub.goodtools.core.ports.DayDensityView
import com.goodhub.goodtools.core.ports.DayFacts
import com.goodhub.goodtools.core.ports.DayKind
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "CalendarScreen"

/** 视图模式：月条带（最细）/ 年条带 / 年份块条带（最粗）。 */
enum class CalZoomMode { month, year, yearGrid }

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
    // S2-2：导航/选择/面板/选期态 + 快照/密度收敛至 ViewModel（进程恢复由 SavedStateHandle 承担）。
    val vm: CalendarViewModel = viewModel(factory = CalendarViewModel.factory(port, snapshotPort))
    val mode by vm.mode.collectAsStateWithLifecycle()
    val year by vm.year.collectAsStateWithLifecycle()
    val month by vm.month.collectAsStateWithLifecycle()
    val selectedDate by vm.selectedDate.collectAsStateWithLifecycle()
    val panelExpanded by vm.panelExpanded.collectAsStateWithLifecycle()
    val panelFull by vm.panelFull.collectAsStateWithLifecycle()
    val showDatePicker by vm.showDatePicker.collectAsStateWithLifecycle()
    val snapshot by vm.snapshot.collectAsStateWithLifecycle()
    val snapshotLoading by vm.snapshotLoading.collectAsStateWithLifecycle()

    val today = remember { LocalDate.now() }
    val context = LocalContext.current
    val nav = LocalShellNav.current
    var todayTick by remember { mutableStateOf(0) }

    // 三档条带各持一份滚动状态：切层互不干扰，回层可归位到当前年/月（UI 局部态，不持久）。
    val monthList = rememberLazyListState(initialFirstVisibleItemIndex = CalIndexMath.centerItem(today))
    val yearList = rememberLazyListState(initialFirstVisibleItemIndex = CalIndexMath.SPAN_YEARS)
    val yearGridList = rememberLazyListState(initialFirstVisibleItemIndex = CalIndexMath.YEAR_BLOCK_COUNT / 2)
    val haptics = LocalHapticFeedback.current
    val screenScope = rememberCoroutineScope()

    // 密度查询回调 remember 固定（2026-11-12）：裸 lambda 每重组新建实例会让条带
    // 整体失去可跳过性，滚动落定切换 year/month 时全量重组 = 滚动顿挫根因之一。
    val monthDensities = remember(vm) { { y: Int, m: Int -> vm.densityOfMonth(y, m) } }
    val yearDensities = remember(vm) { { y: Int -> vm.densityOfYear(y) } }

    // 月网格回调 remember 固定（同 densities 口径）：组合期只读 VM 网格缓存，42 格农历/节气/
    // 节假日计算移出滚动热路径（2026-12-21 流畅性修复——此前 remember(y,m){port.monthGrid}
    // 随 LazyColumn 条目出屏销毁，每次进屏都在 UI 线程现算且无会话级缓存）。
    val monthGrids = remember(vm) { { y: Int, m: Int -> vm.gridOfMonth(y, m) } }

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
                vm.setYear(y)
                vm.setMonth(m)
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) // 跨月落定触感
            }
        }
    }

    // 选中月份跟随：跨月选日（连续滚动里点远处日格 / 日期选择器跳转）时，
    // 月条带滚到选中月块——页头标题（selectDate 已写 year/month）、列表与选中格三方一致。
    LaunchedEffect(selectedDate, mode) {
        val d = selectedDate ?: return@LaunchedEffect
        if (mode != CalZoomMode.month || d.length < 7) return@LaunchedEffect
        val sy = d.substring(0, 4).toIntOrNull() ?: return@LaunchedEffect
        val sm = d.substring(5, 7).toIntOrNull() ?: return@LaunchedEffect
        val settled = CalIndexMath.yearMonthOfItem(
            monthList.firstVisibleItemIndex + CalIndexMath.settleShift(0.0), today,
        )
        if (settled != sy to sm) {
            val target = CalIndexMath.flatMonth(sy, sm) - CalIndexMath.baseFlat(today)
            monthList.animateScrollToItem(target)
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
            if (y != year) {
                vm.setYear(y)
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) // 跨年落定触感（对齐月条带）
            }
        }
    }

    // 密度加载：按当前导航档补齐缺失缓存（后台读端口，结果回写缓存流，fail-closed 空表）。
    LaunchedEffect(year, month, mode) {
        vm.loadDensities(year, month, mode)
        vm.loadGrids(year, month, mode)
    }

    fun resetSelection() {
        vm.resetSelection() // 切档/缩放清选中时面板一并收起，不留空壳。
    }

    // 「今天」归位：滑行回今天的槽位（todayTick 由按钮触发，带惯性不瞬跳）。
    LaunchedEffect(todayTick) {
        if (todayTick > 0) monthList.animateScrollToItem(CalIndexMath.centerItem(today))
    }

    fun goToday() {
        vm.goToday(today)
        todayTick++ // 触发月条带滑回今天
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
                        vm.clearDensityCache()
                        selectedDate?.let { vm.loadSnapshot(it) }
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

    // 选日事实按 selectedDate 记忆化：跨月落定触发的整屏重组不再逐次重算农历/节假日。
    val facts: DayFacts? = remember(selectedDate) { selectedDate?.let { port.dayFacts(it) } }

    // 根布局满屏：条带经 weight 独占页头以下全部空间；日程面板为底部浮层
    // （对齐旧版 _EventPanel 覆盖语义），不挤占条带。
    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(AppDimens.space8),
    ) {
        // 分段标题（苹果日历口径，2026-11-12 手测反馈）：年/月各自 AnimatedContent，
        // 滚动跨月时年份不动、仅月份数字纵滚——不变的分段不重放动画。
        PageHeader(
            showMenu = !showBack,
            title = when (mode) {
                CalZoomMode.month -> "$year 年 $month 月"
                else -> "$year 年"
            },
            subtitle = null,
            showBack = showBack,
            titleContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 「年」「月」字固定在段外（2026-11-12 手测反馈：标题字符不动，仅数字滚）。
                    AnimatedContent(
                        targetState = year,
                        transitionSpec = { calTitleTransitionSpec() },
                        label = "calTitleYear",
                    ) { y ->
                        Text("$y", style = AppType.titleMedium, color = AppPalette.onSurface)
                    }
                    Text(" 年 ", style = AppType.titleMedium, color = AppPalette.onSurface)
                    if (mode == CalZoomMode.month) {
                        // 月份数字固定两位数槽宽（2026-11-15 用户报：9 月→10 月「月」字位移）——
                        // 个位数居中于槽内，后段「月」字位置恒定不随数字位数跳动。
                        AnimatedContent(
                            targetState = month,
                            transitionSpec = { calTitleTransitionSpec() },
                            label = "calTitleMonth",
                        ) { m ->
                            Text(
                                "$m",
                                style = AppType.titleMedium,
                                color = AppPalette.onSurface,
                                modifier = Modifier.widthIn(min = AppDimens.space28),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                        Text(" 月", style = AppType.titleMedium, color = AppPalette.onSurface)
                    }
                }
            },
            actions = {
                IconButton(onClick = { vm.setShowDatePicker(true) }) {
                    Icon(Icons.Filled.DateRange, contentDescription = "跳转到指定日期", tint = AppPalette.onSurfaceVariant)
                }
                // 视图切换（用户回补）：点按循环 月→年→年份块→月（块→月回环对齐基线口径）；
                // 甩出/捏合手势仍为主通道。
                // 文字钮替代图标：Refresh 字形「刷新」语义与「切换视图」功能不符，核心图标集亦无切换字形。
                TextButton(onClick = {
                    vm.setMode(
                        when (mode) {
                            CalZoomMode.month -> CalZoomMode.year
                            CalZoomMode.year -> CalZoomMode.yearGrid
                            CalZoomMode.yearGrid -> CalZoomMode.month
                        },
                    )
                    resetSelection()
                }) { Text("视图", color = AppPalette.onSurfaceVariant) }
                TextButton(onClick = { goToday() }) { Text("今天", color = AppPalette.l1Info) }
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
                grids = monthGrids,
                today = today,
                listState = monthList,
                densities = monthDensities,
                selectedDate = selectedDate,
                onDayClick = { date -> vm.selectDate(date) },
                onZoomOut = {
                    vm.setMode(CalZoomMode.year)
                    resetSelection()
                },
            )
            CalZoomMode.year -> YearBand(
                grids = monthGrids,
                today = today,
                listState = yearList,
                densities = yearDensities,
                selectedDate = selectedDate,
                onMonthClick = { y, m ->
                    vm.setYear(y)
                    vm.setMonth(m)
                    vm.setMode(CalZoomMode.month)
                    resetSelection()
                },
                onZoomOut = { vm.setMode(CalZoomMode.yearGrid) },
                onZoomIn = {
                    vm.setMode(CalZoomMode.month)
                    resetSelection()
                },
            )
            CalZoomMode.yearGrid -> YearGridBand(
                today = today,
                listState = yearGridList,
                onYearClick = { y ->
                    vm.setYear(y)
                    vm.setMode(CalZoomMode.year)
                    resetSelection()
                },
                onZoomIn = {
                    vm.setMode(CalZoomMode.year)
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
            onFullChange = { vm.setPanelFull(it) },
            onClose = { vm.setPanelExpanded(false) },
        ) {
            if (date != null && currentFacts != null) {
                DayFactsCard(date, currentFacts)
            }
            CalendarSnapshotCard(
                view = snapshot,
                loading = snapshotLoading,
                onAuthorize = { openAppSettings(context) },
                onRetry = { selectedDate?.let { vm.loadSnapshot(it) } },
            )
        }
    }
    // 右下「全屏/半屏」FAB 已删（用户口径）：升降档全靠把手拖拽 + 滚动接力手势。
    // L4 跳转到指定日期：远日期直达（甩出→年份块→点年→点月四级导航的等价可见控件）。
    if (showDatePicker) {
        val pickerState = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { vm.setShowDatePicker(false) },
            confirmButton = {
                TextButton(onClick = {
                    val millis = pickerState.selectedDateMillis
                    if (millis != null) {
                        val d = java.time.Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
                        val ds = d.toString()
                        vm.selectDate(ds)
                        vm.setPanelFull(false)
                        screenScope.launch {
                            monthList.animateScrollToItem(
                                CalIndexMath.flatMonth(d.year, d.monthValue) - CalIndexMath.baseFlat(today),
                            )
                        }
                    }
                    vm.setShowDatePicker(false)
                }) { Text("跳转") }
            },
            dismissButton = { TextButton(onClick = { vm.setShowDatePicker(false) }) { Text("取消") } },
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

/**
 * 双指捏合缩放（基线 _onPinch 口径）：两指间距较手势起点收 ≥25% 触发 zoomOut
 * （切更粗层），张 ≥25% 触发 zoomIn（切更细层）；每次捏合手势至多触发一次。
 * 甩出自动升档已按 2026-11-12 用户裁决移除（有捏合+视图钮双通道后冗余）。
 */
@Composable
private fun Modifier.pinchZoom(onZoomOut: () -> Unit, onZoomIn: () -> Unit): Modifier {
    // 回调经 rememberUpdatedState 注入、pointerInput(Unit) 固定 key：
    // 回调实例每重组新建时若作 key 会让手势检测器反复重启，打断滚动（顿挫根因之一）。
    val zoomOutState = rememberUpdatedState(onZoomOut)
    val zoomInState = rememberUpdatedState(onZoomIn)
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var startDist = 0f
            while (true) {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                if (pressed.size < 2) break
                // 双指捏合期间消费全部指针事件：捏合与条带滚动互斥，
                // 防并行误触滚动（2026-11-12 手测反馈）；单指滚动不受影响。
                event.changes.forEach { change -> if (!change.isConsumed) change.consume() }
                val dist = (pressed[0].position - pressed[1].position).getDistance()
                if (startDist == 0f) {
                    startDist = dist
                } else if (dist > 0f) {
                    val ratio = dist / startDist
                    if (ratio <= 0.75f) {
                        zoomOutState.value()
                        break
                    }
                    if (ratio >= 1.25f) {
                        zoomInState.value()
                        break
                    }
                }
            }
        }
    }
}

/** 月条带：±100 年无限纵滑自由滚动（不吸附月边界），42 格月网格 + 密度点。 */
@Composable
private fun MonthBand(
    grids: (Int, Int) -> List<CalendarDayCell>,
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
            .fillMaxSize()
            // 月档无更细层，捏合张开为空操作；收合仍可切年档（基线三通道口径）。
            .pinchZoom(onZoomOut = onZoomOut, onZoomIn = {}),
        userScrollEnabled = true,
    ) {
        items(CalIndexMath.MONTH_ITEM_COUNT) { index ->
            val (y, m) = CalIndexMath.yearMonthOfItem(index, today)
            val cells = grids(y, m)
            val dayDensities = densities(y, m)
            // 月份分隔（手测口径 2026-11-12）：每月块恒显「N 年 N 月」签 + 底部 hairline，
            // 月份之间视觉明确分隔；条带本身无吸附 = 长图式连续滚动，签即滚动锚点。
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "$y 年 $m 月",
                    style = AppType.micro,
                    color = AppPalette.textMuted,
                    modifier = Modifier.padding(horizontal = AppDimens.space8, vertical = AppDimens.space4),
                )
                // 月块行数随当月实际行数走（2026-11-14 收敛裁决）：不再恒渲染 6 行——
                // 邻月补位空白行是恒常灰空区，视觉重心失衡；月块边界 = 当月首末行。
                val lastRow = (cells.indexOfLast { it.isCurrentMonth } / 7).coerceAtLeast(0)
                for (row in 0..lastRow) {
                    Row(Modifier.fillMaxWidth()) {
                        for (col in 0 until 7) {
                            val cell = cells.getOrNull(row * 7 + col)
                            // 邻月补位格空白（2026-11-12 手测反馈：交界处不放日期）——
                            // 保留 6 行网格与月界高度，仅本月日期渲染。
                            if (cell != null && cell.isCurrentMonth) {
                                val total = dayDensities[cell.date]?.total ?: 0
                                DayCellView(
                                    cell = cell,
                                    selected = selectedDate == cell.date,
                                    isToday = cell.date == today.toString(),
                                    onClick = { onDayClick(cell.date) },
                                    densityLevel = densityLevelOf(total),
                                    showMonthBadge = false,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                AppDivider(modifier = Modifier.padding(top = AppDimens.space4))
            }
        }
    }
}

/** 年条带：一年一项（12 迷你月），甩出放大到年份块、点迷你月缩进回月档。 */
@Composable
private fun YearBand(
    grids: (Int, Int) -> List<CalendarDayCell>,
    today: LocalDate,
    listState: androidx.compose.foundation.lazy.LazyListState,
    densities: (Int) -> Map<String, DayDensityView>,
    selectedDate: String?,
    onMonthClick: (Int, Int) -> Unit,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
) {
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxSize()
            .pinchZoom(onZoomOut = onZoomOut, onZoomIn = onZoomIn),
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
                            val cells = grids(y, m)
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
                                    .height(AppDimens.space84)
                                    .border(
                                        AppDimens.borderWidth,
                                        if (isCurrent) AppPalette.l1Info else AppPalette.hairline,
                                        RoundedCornerShape(AppDimens.radiusSm),
                                    )
                                    .clickable(
                                        onClickLabel = "进入 $y 年 $m 月",
                                        role = androidx.compose.ui.semantics.Role.Button,
                                    ) { onMonthClick(y, m) },
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(AppDimens.space2),
                                    modifier = Modifier.padding(horizontal = AppDimens.space4, vertical = AppDimens.space2),
                                ) {
                                    Text(
                                        "${m}月",
                                        style = AppType.micro,
                                        color = if (isCurrent) AppPalette.l1Info else AppPalette.onSurface,
                                    )
                                    // 迷你月信息色块（2026-11-14 收敛裁决）：7sp×42 格日号低于可读下限，
                                    // 退为着色块——休/班（语义色）+ 周末/常规（中性梯度）+ 今天/选中（强调）。
                                    for (r in 0 until 6) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(AppDimens.space2), modifier = Modifier.fillMaxWidth()) {
                                            for (c in 0 until 7) {
                                                val cell = cells.getOrNull(r * 7 + c)
                                                val date = cell?.date
                                                val blockColor = when {
                                                    cell == null || !cell.isCurrentMonth -> Color.Transparent
                                                    date == selectedDate -> AppPalette.l2Accent
                                                    date == today.toString() -> AppPalette.l1Info
                                                    cell.kind == DayKind.holiday -> AppPalette.l2Accent.copy(alpha = 0.55f)
                                                    cell.kind == DayKind.workday -> AppPalette.l1Info.copy(alpha = 0.55f)
                                                    date in weekendDates -> AppPalette.onSurfaceVariant.copy(alpha = 0.5f)
                                                    else -> AppPalette.onSurfaceVariant.copy(alpha = 0.22f)
                                                }
                                                Box(
                                                    Modifier
                                                        .weight(1f)
                                                        .height(AppDimens.space6)
                                                        .background(blockColor, RoundedCornerShape(AppDimens.radiusBadge)),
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
    onZoomIn: () -> Unit,
) {
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            // 最粗层无甩出放大（基线口径），捏合仅承载张开缩回年档。
            .pinchZoom(onZoomOut = {}, onZoomIn = onZoomIn),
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
                                    .height(AppDimens.space52)
                                    .border(
                                        AppDimens.borderWidth,
                                        if (isCurrent) AppPalette.l1Info else AppPalette.hairline,
                                        RoundedCornerShape(AppDimens.radiusSm),
                                    )
                                    .clickable(
                                        onClickLabel = "进入 $y 年",
                                        role = androidx.compose.ui.semantics.Role.Button,
                                    ) { onYearClick(y) },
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

/**
 * 分段标题数字过渡（苹果日历口径）：数值递增新值从下滑入、旧值上滑出，递减反向；
 * 120ms EaseOut 禁 Spring——只动变化的段，未变分段不重放（2026-11-12 手测反馈）。
 */
private fun <T : Comparable<T>> AnimatedContentTransitionScope<T>.calTitleTransitionSpec(): ContentTransform {
    val up = targetState > initialState
    return if (up) {
        (slideInVertically { it / 2 } + fadeIn(tween(120, easing = CalEaseOut))) togetherWith
            (slideOutVertically { -it / 2 } + fadeOut(tween(120, easing = CalEaseOut)))
    } else {
        (slideInVertically { -it / 2 } + fadeIn(tween(120, easing = CalEaseOut))) togetherWith
            (slideOutVertically { it / 2 } + fadeOut(tween(120, easing = CalEaseOut)))
    }
}

/** 把手行日期标签：M月D日 周X（对齐旧版 _EventPanel 把手行）。 */
private fun handleDateLabel(date: String?): String {
    val d = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return ""
    val week = d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.CHINESE)
    return "${d.monthValue}月${d.dayOfMonth}日 $week"
}

/**
 * 当日只读快照面板（对齐旧版 _EventPanel 四档吸附）：peek 200dp / 半屏 0.5 /
 * 近全屏 0.85 / 全屏（视口高−180dp）。把手行 = 抓手 + 日期文字 + 热区 44dp，
 * 点把手 = 滑出收起（旧版拍板口径 + 基线 _dismiss 滑出补齐）；拖拽松手：下甩过速度
 * 阈值或拉到 peek 以下过位移阈值即滑出关闭，否则吸附最近档。展开时由外部「全屏/半屏」钮升降档。
 * UNCERTAIN: [2026-11-10] 滚动接力链（列表顶下拉降档/内容不足上推升档）已实现，
 *   待真机复验手感（设备到位走查后删标）。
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
    val peek = AppDimens.space200
    val half = screenH * 0.5f
    val fullH = screenH - AppDimens.space180
    // near 档须低于 fullH（screenH-180dp），否则档位表无序：吸附会选到超上限的档、
    // 拖拽 clamp 与目标档互相矛盾（真机 800dp 屏上 near=680 > fullH=620 复现）。
    val near = minOf(screenH * 0.85f, fullH - AppDimens.space60)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val scope = rememberCoroutineScope()
    val height = remember { Animatable(half.value) } // 单位：dp 数值（Animatable 仅支持 Float）
    var dragBasePx by remember { mutableStateOf<Float?>(null) }

    // Back 分级降档（2026-11-15 用户裁决，对齐地图面板口径）：near/full/half 态
    // BACK 吸到更低档并消费事件，peek 态不拦（放行弹回上一页）——逐级退出而非一步到底。
    BackHandler(enabled = height.value > peek.value + 1f) {
        val lower = listOf(peek, half, near)
            .filter { it.value < height.value - 1f }
            .maxByOrNull { it.value } ?: peek
        scope.launch { height.animateTo(lower.value, tween(180, easing = CalEaseOut)) }
    }

    // 关闭统一滑出口径（对齐基线 _dismiss）：180ms EaseOut 收到 0 再 onClose，
    // 面板随 visible=false 离开组合；下次展开由 remember 重建 Animatable。
    fun dismissAnimated() {
        onFullChange(false)
        scope.launch {
            height.animateTo(0f, tween(180, easing = CalEaseOut))
            onClose()
        }
    }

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
                // 内容已到底仍下滑：面板降档跟随；低于 peek 阈值即滑出关闭。
                if (dy > 0) {
                    val next = height.value - dy / density.density
                    if (next <= peek.value - 24f) {
                        dismissAnimated()
                    } else {
                        scope.launch { height.snapTo(next.coerceAtLeast(peek.value)) }
                    }
                    return androidx.compose.ui.geometry.Offset(0f, dy)
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }

    PanelSurface(
        modifier = modifier
            .fillMaxWidth()
            .height(height.value.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AppDimens.space44)
                    // 把手行点按 = 滑出关闭（旧版拍板口径 + 滑出补齐）；拖拽仍走三档吸附。
                    .clickable(
                        onClickLabel = "收起日程面板",
                        role = androidx.compose.ui.semantics.Role.Button,
                    ) { dismissAnimated() }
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
                                dismissAnimated()
                            } else {
                                val target = listOf(peek, half, near, fullH)
                                    .minBy { abs(it.value - h) }
                                onFullChange(target >= fullH - AppDimens.space1)
                                scope.launch { height.animateTo(target.value, tween(180, easing = CalEaseOut)) }
                            }
                        },
                    ),
            ) {
                // 日历弹出页美化（2026-11-15 用户裁决）：手柄退役——拖拽/点按在整条
                // 顶栏上，手柄纯装饰且无档位语义（面板档位跟日期内容走）；日期居中显示。
                Text(
                    handleDateLabel(date),
                    style = AppType.compact,
                    color = AppPalette.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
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
