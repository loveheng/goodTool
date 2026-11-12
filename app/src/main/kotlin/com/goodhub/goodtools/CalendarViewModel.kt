// 日历页承载层（S2-2 页级 VM 样板复用）：导航/选择/面板/选期态 + 当日快照 + 逐日密度
// 收敛至 ViewModel；导航态经 SavedStateHandle 进程恢复（G1：杀进程零丢失），
// 快照/密度为瞬时数据态（重新拉取，不落盘）。后台加载走 viewModelScope + io 调度器，
// 顺带消除原屏幕的 Handler(Looper) 主线程回投（K3）。
package com.goodhub.goodtools

import androidx.lifecycle.AbstractSavedStateViewModelFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
        }
    }

    fun densityOfMonth(y: Int, m: Int): Map<String, DayDensityView> =
        _densityCache.value["%04d-%02d".format(y, m)] ?: emptyMap()

    fun densityOfYear(y: Int): Map<String, DayDensityView> =
        _densityCache.value["Y:$y"] ?: densityOfMonth(y, 12).filterKeys { it.startsWith("$y-") }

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
