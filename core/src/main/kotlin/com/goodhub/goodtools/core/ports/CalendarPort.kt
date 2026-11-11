// 日历离线信息层（移植自 lib/ui_ports/calendar_port.dart 的 dayFacts / monthFacts 纯函数，
// 并复用 :core MarkerMath.monthGrid 的 42 格）。零权限、零平台源、纯 JVM，可 headless 单测。
// 事件 / 标记快照依赖系统日历与标记平台源，属后续子任务，不进本端口。
package com.goodhub.goodtools.core.ports

import com.goodhub.goodtools.core.calendar.CnHolidayProvider
import com.goodhub.goodtools.core.calendar.DateMath
import com.goodhub.goodtools.core.calendar.HolidayProvider
import com.goodhub.goodtools.core.calendar.LunarMath
import com.goodhub.goodtools.core.calendar.MarkerMath
import java.time.LocalDate

enum class DayKind { normal, holiday, workday }

/** 单日离线事实：农历 / 节气 / 法定节假日，类型化，UI 不碰内核结果。 */
data class DayFacts(
    val lunarLabel: String = "",
    val solarTerm: String = "",
    val holidayName: String? = null,
    val kind: DayKind = DayKind.normal,
    val description: String? = null,
) {
    val isHoliday: Boolean get() = kind == DayKind.holiday
    val isWorkday: Boolean get() = kind == DayKind.workday
}

/** 42 格月网格单格视图（收敛 :core DayCell 与 HolidayEntry，UI 只吃本类型）。 */
data class CalendarDayCell(
    val date: String,
    val dayOfMonth: Int,
    val lunarLabel: String,
    val solarTerm: String,
    val holidayName: String?,
    val kind: DayKind,
    val isWorkday: Boolean,
    val isCurrentMonth: Boolean,
    val badge: String,
)

class CalendarPort(
    private val holidays: HolidayProvider = CnHolidayProvider.cnHolidayBundled,
) {
    /** 单日离线事实；非法日期回空事实（与 Dart 原型一致，不抛错）。 */
    fun dayFacts(date: String): DayFacts {
        val parsed = DateMath.parseDate(date) ?: return DayFacts()
        val lunar = LunarMath.describe(parsed)
        val term = lunar.solarTerm
        val label = if (term.isNotEmpty()) term else lunar.label
        val entry = holidays.between(date, date).firstOrNull()
        return DayFacts(
            lunarLabel = label,
            solarTerm = term,
            holidayName = entry?.name,
            kind = kindOf(entry?.type),
            description = entry?.description,
        )
    }

    /** 整月 1..月末逐日事实；非法月份回空列表。 */
    fun monthFacts(year: Int, month: Int): List<DayFacts> {
        if (month !in 1..12) return emptyList()
        val days = LocalDate.of(year, month, 1).lengthOfMonth()
        return (1..days).map { d -> dayFacts(DateMath.fmt(LocalDate.of(year, month, d))) }
    }

    /** 42 格月网格（周一为首列）：复用 :core 的农历 / 节气 / 节假日 / 工作日判定。 */
    fun monthGrid(year: Int, month: Int, firstDayOfWeek: Int = 1): List<CalendarDayCell> {
        if (month !in 1..12) return emptyList()
        return MarkerMath.monthGrid(year, month, firstDayOfWeek, holidays, emptyList()).map { cell ->
            val parsed = DateMath.parseDate(cell.date)
            val entry = holidays.between(cell.date, cell.date).firstOrNull()
            val term = cell.solarTerm ?: ""
            CalendarDayCell(
                date = cell.date,
                dayOfMonth = parsed?.dayOfMonth ?: 0,
                lunarLabel = if (term.isNotEmpty()) term else cell.lunar,
                solarTerm = term,
                holidayName = entry?.name,
                kind = kindOf(entry?.type),
                isWorkday = cell.isWorkday,
                isCurrentMonth = cell.isCurrentMonth,
                badge = cell.badge,
            )
        }
    }

    private fun kindOf(type: String?): DayKind = when (type) {
        "workday" -> DayKind.workday
        "holiday" -> DayKind.holiday
        else -> DayKind.normal
    }
}
