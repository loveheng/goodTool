// 日历页承载层（S2-2 页级 VM 样板复用）：导航/选择/面板/选期态 + 当日快照 + 逐日密度
// 收敛至 ViewModel；导航态经 SavedStateHandle 进程恢复（G1：杀进程零丢失），
// 快照/密度为瞬时数据态（重新拉取，不落盘）。后台加载走 viewModelScope + io 调度器，
// 顺带消除原屏幕的 Handler(Looper) 主线程回投（K3）。
package com.goodhub.goodtools

import androidx.lifecycle.AbstractSavedStateViewModelFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.goodhub.goodtools.core.ports.CalendarDayCell
import com.goodhub.goodtools.core.ports.CalendarPort
import com.goodhub.goodtools.core.ports.CalendarSnapshotPort
import com.goodhub.goodtools.core.ports.CalendarSnapshotView
import com.goodhub.goodtools.core.ports.DayDensityView
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class CalendarViewModel(
    private val port: CalendarPort,
    private val snapshotPort: CalendarSnapshotPort,
    private val handle: SavedStateHandle,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val today: LocalDate = LocalDate.now()

    // —— 持久化导航/选择态（SavedStateHandle 进程恢复）——
    private val _mode = MutableStateFlow(
        CalZoomMode.valueOf(handle["mode"] as? String ?: CalZoomMode.month.name),
    )
    val mode: StateFlow<CalZoomMode> = _mode.asStateFlow()
    val year: StateFlow<Int> = handle.getStateFlow("year", today.year)
    val month: StateFlow<Int> = handle.getStateFlow("month", today.monthValue)
    val selectedDate: StateFlow<String?> = handle.getStateFlow<String?>("selectedDate", null)
    val panelExpanded: StateFlow<Boolean> = handle.getStateFlow("panelExpanded", false)
    val panelFull: StateFlow<Boolean> = handle.getStateFlow("panelFull", false)
    val showDatePicker: StateFlow<Boolean> = handle.getStateFlow("showDatePicker", false)

    // —— 瞬时数据态（重新拉取，不落盘）——
    private val _snapshot = MutableStateFlow<CalendarSnapshotView?>(null)
    val snapshot: StateFlow<CalendarSnapshotView?> = _snapshot.asStateFlow()
    private val _snapshotLoading = MutableStateFlow(false)
    val snapshotLoading: StateFlow<Boolean> = _snapshotLoading.asStateFlow()
    private val _densityCache = MutableStateFlow<Map<String, Map<String, DayDensityView>>>(emptyMap())
    val densityCache: StateFlow<Map<String, Map<String, DayDensityView>>> = _densityCache.asStateFlow()

    // —— UDF 入口 ——
    fun setMode(m: CalZoomMode) { _mode.value = m; handle["mode"] = m.name }
    fun setYear(y: Int) { handle["year"] = y }
    fun setMonth(m: Int) { handle["month"] = m }
    fun setPanelExpanded(v: Boolean) { handle["panelExpanded"] = v }
    fun setPanelFull(v: Boolean) { handle["panelFull"] = v }
    fun togglePanelFull() {
        val cur = handle["panelFull"] as? Boolean ?: false
        handle["panelFull"] = !cur
    }
    fun setShowDatePicker(v: Boolean) { handle["showDatePicker"] = v }

    fun selectDate(date: String) {
        handle["selectedDate"] = date
        // 页头年月跟随选中格所在月：连续滚动里点跨月日格（如 2027-01-03）时，
        // 页头不再钉在旧月份，面板日期与标题恢复因果。
        date.takeIf { it.length >= 7 }?.let { d ->
            d.substring(0, 4).toIntOrNull()?.let { handle["year"] = it }
            d.substring(5, 7).toIntOrNull()?.let { handle["month"] = it }
        }
        handle["panelExpanded"] = true
        loadSnapshot(date)
    }

    fun resetSelection() {
        handle["selectedDate"] = null
        handle["panelExpanded"] = false
        _snapshot.value = null
        _snapshotLoading.value = false
    }

    fun goToday(today: LocalDate) {
        handle["year"] = today.year
        handle["month"] = today.monthValue
        setMode(CalZoomMode.month)
        handle["selectedDate"] = today.toString()
        if ((handle["panelExpanded"] as? Boolean) == true) loadSnapshot(today.toString())
    }

    fun loadSnapshot(date: String) {
        _snapshotLoading.value = true
        viewModelScope.launch {
            val result = withContext(io) {
                runCatching { snapshotPort.snapshot(date) }.getOrDefault(
                    CalendarSnapshotView(date = date, errorCode = "ERR_CALENDAR_SNAPSHOT_FAILED", message = null),
                )
            }
            // 日期守卫（对齐旧版 _eventsDate）：慢的旧日响应不得覆盖新选中日快照。
            if (selectedDate.value == date) {
                _snapshot.value = result
                _snapshotLoading.value = false
            }
        }
    }

    fun clearDensityCache() { _densityCache.value = emptyMap() }

    /**
     * 缓存窗口化裁剪（内存面上限）：以导航锚点为中心，密度缓存保留 ±30 个月
     * （年档加载 Y:year + 月键的最大跨度），月网格保留 ±36 个月（预热窗口
     * year 档 ±30 个月的余量）。UI 甩动到窗口边缘时缓存条目自然逐出再补，
     * 不再有「±100 年全驻内存」的无界增长。
     */
    private fun trimCaches(anchorYear: Int, anchorMonth: Int) {
        val anchor = anchorYear * 12 + (anchorMonth - 1)
        fun within(key: String, spanMonths: Int): Boolean {
            val t = if (key.startsWith("Y:")) {
                key.substring(2).toIntOrNull()?.let { it * 12 + 6 } ?: return false
            } else {
                key.substring(0, 4).toIntOrNull()?.let { it * 12 + key.substring(5, 7).toInt() - 1 } ?: return false
            }
            return kotlin.math.abs(t - anchor) <= spanMonths
        }
        _densityCache.value = _densityCache.value.filterKeys { within(it, 30) }
        _gridCache.value = _gridCache.value.filterKeys { within(it, 36) }
    }

    /** 按当前导航档补齐缺失的密度缓存（后台读端口，结果回写缓存流）。 */
    fun loadDensities(year: Int, month: Int, mode: CalZoomMode) {
        val monthKey = "%04d-%02d".format(year, month)
        val yearKey = "Y:$year"
        val keys = when (mode) {
            CalZoomMode.month -> listOf(monthKey)
            CalZoomMode.year, CalZoomMode.yearGrid -> listOf(monthKey, yearKey)
        }
        val missing = keys.filter { it !in _densityCache.value }
        if (missing.isEmpty()) return
        viewModelScope.launch {
            for (key in missing) {
                val loaded = withContext(io) {
                    runCatching {
                        val (start, end) = rangeOf(key)
                        snapshotPort.density(start, end).associateBy { it.date }
                    }.getOrDefault(emptyMap())
                }
                _densityCache.value = _densityCache.value + (key to loaded)
            }
            trimCaches(handle["year"] ?: today.year, handle["month"] ?: today.monthValue)
        }
    }

    fun densityOfMonth(y: Int, m: Int): Map<String, DayDensityView> =
        _densityCache.value["%04d-%02d".format(y, m)] ?: emptyMap()

    fun densityOfYear(y: Int): Map<String, DayDensityView> =
        _densityCache.value["Y:$y"] ?: densityOfMonth(y, 12).filterKeys { it.startsWith("$y-") }

    // —— 月网格缓存（2026-12-21 滚动流畅性修复）：42 格农历/节气/节假日逐格计算移出组合期热路径。
    // 组合期只读本缓存；miss 同步现算一次兜底（预热窗口外快速甩动的罕见路径），常规路径由
    // loadGrids 后台预热补齐。缓存读写全在主线程（组合期 + launch 体回写），与 densityCache 同纪律。
    private val _gridCache = MutableStateFlow<Map<String, List<CalendarDayCell>>>(emptyMap())
    private val gridPending = mutableSetOf<String>()

    /** 月网格读取：优先缓存；miss 同步现算一次并入缓存（每会话每月份至多一次）。 */
    fun gridOfMonth(y: Int, m: Int): List<CalendarDayCell> {
        val key = gridKey(y, m)
        _gridCache.value[key]?.let { return it }
        val cells = port.monthGrid(y, m)
        _gridCache.value = _gridCache.value + (key to cells)
        trimCaches(handle["year"] ?: today.year, handle["month"] ?: today.monthValue)
        return cells
    }

    /** 预热当前导航档附近的月网格窗口（后台逐月补算，条带甩动时组合期零现算）。 */
    fun loadGrids(year: Int, month: Int, mode: CalZoomMode) {
        val span = when (mode) {
            CalZoomMode.month -> 12
            CalZoomMode.year -> 30
            CalZoomMode.yearGrid -> return
        }
        val targets = (-span..span).map { off ->
            val t = year * 12 + (month - 1) + off
            val y = Math.floorDiv(t, 12)
            val m = Math.floorMod(t, 12) + 1
            Triple(y, m, gridKey(y, m))
        }.filter { (_, _, key) -> key !in _gridCache.value && key !in gridPending }
        if (targets.isEmpty()) return
        gridPending += targets.map { it.third }
        viewModelScope.launch {
            for ((y, m, key) in targets) {
                val cells = withContext(io) { port.monthGrid(y, m) }
                _gridCache.value = _gridCache.value + (key to cells)
                gridPending -= key
            }
            trimCaches(year, month)
        }
    }

    private fun gridKey(y: Int, m: Int) = "%04d-%02d".format(y, m)

    private fun rangeOf(key: String): Pair<String, String> {
        val d = if (key.startsWith("Y:")) {
            LocalDate.of(key.substring(2).toInt(), 1, 1)
        } else {
            LocalDate.parse("$key-01")
        }
        return if (d.dayOfMonth == 1 && d.monthValue == 1) {
            d.toString() to LocalDate.of(d.year, 12, 31).toString()
        } else {
            d.toString() to d.withDayOfMonth(d.lengthOfMonth()).toString()
        }
    }

    companion object {
        fun factory(port: CalendarPort, snapshotPort: CalendarSnapshotPort) =
            object : AbstractSavedStateViewModelFactory() {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(key: String, modelClass: Class<T>, handle: SavedStateHandle): T =
                    CalendarViewModel(port, snapshotPort, handle) as T
            }
    }
}
