// 时间推演纯函数内核（移植自 lib/tools/calendar/date_math.dart，calendar.md F 拍板）。
//
// **F1 纯函数纪律**：本文件**禁止 now()**——所有基准日期由调用方
// 显式注入，保证同输入恒同输出（确定性单测纪律）。
package com.goodhub.goodtools.core.calendar

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * 日期解析与推演工具集。
 */
object DateMath {
    private val dateRe = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$")

    /**
     * 严格解析 `YYYY-MM-DD`；格式非法或**日期溢出**（如 `2026-02-31`）返回 null
     * ——`LocalDate` 会把溢出日滚动到下月，必须显式回判（否则静默算错一天）。
     */
    fun parseDate(raw: String?): LocalDate? {
        if (raw == null) return null
        val m = dateRe.matchEntire(raw.trim()) ?: return null
        val y = m.groupValues[1].toInt()
        val mo = m.groupValues[2].toInt()
        val d = m.groupValues[3].toInt()
        return try {
            val dt = LocalDate.of(y, mo, d)
            if (dt.year != y || dt.monthValue != mo || dt.dayOfMonth != d) null else dt
        } catch (e: Exception) {
            null
        }
    }

    /** 格式化为 `YYYY-MM-DD`。 */
    fun fmt(d: LocalDate): String =
        String.format("%04d-%02d-%02d", d.year, d.monthValue, d.dayOfMonth)

    /** 日历天数差（`end − start`，两端按日界取整）。 */
    fun totalDays(start: LocalDate, end: LocalDate): Int =
        ChronoUnit.DAYS.between(start, end).toInt()

    /** **F4 成分跨度**结果。 */
    data class Span(val years: Int, val months: Int, val days: Int, val hours: Int)

    /**
     * **F4 成分跨度**：严格按日期成分（年/月/日）计算，不用毫秒相除——
     * 大小月与闰年由 [addMonths] 的月末 clamp 承担，避免「31 天 = 1 个月」这类近似误差。
     *
     * 做法：从 start 逐**整月**推进（先年、后月）直到再进一月就超过 end，
     * 剩余部分即天数。比「月份相减 + 借位」稳——借位法在 `1/31 → 3/1` 上会算错。
     */
    fun span(start: LocalDateTime, end: LocalDateTime): Span {
        val forward = !end.isBefore(start)
        val from = if (forward) start else end
        val to = if (forward) end else start

        var years = 0
        var cursor = from
        while (!addMonths(cursor, 12).isAfter(to)) {
            cursor = addMonths(cursor, 12)
            years++
        }
        var months = 0
        while (!addMonths(cursor, 1).isAfter(to)) {
            cursor = addMonths(cursor, 1)
            months++
        }
        val days = ChronoUnit.DAYS.between(cursor.toLocalDate(), to.toLocalDate()).toInt()
        val hours = to.hour - cursor.hour
        val s = if (forward) 1 else -1
        return Span(years * s, months * s, days * s, hours * s)
    }

    /**
     * 是否工作日。优先级：**调休补班 > 法定节假日 > 周末**
     * （国务院调休会把某个周末变成工作日，故 adjustments 最先判定）。
     */
    fun isWorkday(d: LocalDate, holidays: HolidayProvider): Boolean {
        val ds = fmt(d)
        for (e in holidays.between(ds, ds)) {
            if (e.date != ds) continue
            if (e.type == "workday") return true
            if (e.type == "holiday") return false
        }
        val wd = d.dayOfWeek
        return wd != java.time.DayOfWeek.SATURDAY && wd != java.time.DayOfWeek.SUNDAY
    }

    /** 区间工作日数（含首尾；周末与法定假不计，调休补班计入）。 */
    fun workdays(start: LocalDate, end: LocalDate, holidays: HolidayProvider): Int {
        var count = 0
        var cur = start
        while (!cur.isAfter(end)) {
            if (isWorkday(cur, holidays)) count++
            cur = cur.plusDays(1)
        }
        return count
    }

    /**
     * **F2 组合顺序**：`days → months → workdays → hours`。
     *
     * 文档规定 `months` 不得与 `workdays`/`hours` 混合；若调用方同时传入，
     * 按上述顺序**依次应用**（而非拒绝或静默择一）。
     */
    fun addDelta(
        base: LocalDateTime,
        days: Int = 0,
        months: Int = 0,
        workdays: Int = 0,
        hours: Int = 0,
        holidays: HolidayProvider? = null,
    ): LocalDateTime {
        val h = holidays ?: EmptyHolidayProvider()
        var cur = base.plusDays(days.toLong())
        if (months != 0) cur = addMonths(cur, months)
        if (workdays != 0) {
            val d = addWorkdays(cur.toLocalDate(), workdays, h)
            cur = d.atTime(cur.toLocalTime())
        }
        if (hours != 0) cur = cur.plusHours(hours.toLong())
        return cur
    }

    /** 加 N 月：**月末 clamp**（1/31 + 1 月 = 2/28 平年，不滚到 3/3）。 */
    fun addMonths(d: LocalDateTime, n: Int): LocalDateTime {
        val total = d.monthValue - 1 + n
        // Dart ~/ 是 floor 除法、% 是欧几里得模——负 total 时 Kotlin 截断除法会算错，
        // 必须用 Math.floorDiv/floorMod。
        val y = d.year + Math.floorDiv(total, 12)
        val mo = Math.floorMod(total, 12) + 1
        val lastDay = YearMonth.of(y, mo).lengthOfMonth()
        return d.withYear(y).withMonth(mo).withDayOfMonth(minOf(d.dayOfMonth, lastDay))
    }

    /** 加 N 个工作日（负数为回溯）：逐日步进并仅在工作日计数。 */
    fun addWorkdays(d: LocalDate, n: Int, holidays: HolidayProvider): LocalDate {
        val step = if (n >= 0) 1 else -1
        var remain = kotlin.math.abs(n)
        var cur = d
        while (remain > 0) {
            cur = cur.plusDays(step.toLong())
            if (isWorkday(cur, holidays)) remain--
        }
        return cur
    }

    /** 区间内法定节假日明细（供 `workdays_between` 的 `holidays` 字段；对齐 Dart 出参 = date/name 两键）。 */
    fun holidaysIn(start: LocalDate, end: LocalDate, holidays: HolidayProvider): List<Map<String, Any?>> =
        holidays.between(fmt(start), fmt(end))
            .filter { it.type == "holiday" }
            .map { linkedMapOf<String, Any?>("date" to it.date, "name" to it.name) }

    /** 区间内调休补班明细（供 `workdays_between` 的 `adjustments` 字段；对齐 Dart 出参 = date/name/type 三键）。 */
    fun adjustmentsIn(start: LocalDate, end: LocalDate, holidays: HolidayProvider): List<Map<String, Any?>> =
        holidays.between(fmt(start), fmt(end))
            .filter { it.type == "workday" }
            .map {
                linkedMapOf<String, Any?>(
                    "date" to it.date,
                    "name" to it.name,
                    "type" to it.type,
                )
            }
}
