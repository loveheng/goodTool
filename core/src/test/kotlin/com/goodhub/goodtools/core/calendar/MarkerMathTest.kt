// P2-⑥ 标记周年推演 + 月网格测试（移植自 test/marker_math_test.dart
// 「周年展开」+「月网格」组；端到端组经 Actor/store/工具面，随模块 #8 移植）。
package com.goodhub.goodtools.core.calendar

import java.time.LocalDate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MarkerMathTest {

    // ---------------- 周年展开（calendar.md Markers 语义） ----------------

    @Test
    fun `年度标记：anniversaryCount ordinalCount daysRemaining 以基准日起算`() {
        val markers = listOf(
            CalendarMarker("mk_1", "妈妈生日", "2018-10-19", 2018, "birthday"),
        )
        val out = MarkerMath.expand(markers, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31))
        assertEquals(1, out.size)
        val m = out.single()
        assertEquals("2026-10-19", m.date)
        assertEquals(8, m.anniversaryCount) // 2026 − 2018
        assertEquals(9, m.ordinalCount) // 第 9 个生日
        assertEquals(18, m.daysRemaining) // 以 rangeStart 2026-10-01 为基准
    }

    @Test
    fun `多年区间展开多年实例并排序`() {
        val markers = listOf(
            CalendarMarker("mk_1", "纪念日", "2020-05-20", 2020, "anniversary"),
        )
        val out = MarkerMath.expand(markers, LocalDate.of(2024, 1, 1), LocalDate.of(2026, 12, 31))
        assertEquals(listOf("2024-05-20", "2025-05-20", "2026-05-20"), out.map { it.date })
        assertEquals(6, out.last().anniversaryCount)
    }

    @Test
    fun `非年度标记只在起始日当天出现`() {
        val markers = listOf(
            CalendarMarker("mk_2", "入职日", "2022-03-01", 2022, "milestone", isAnnual = false),
        )
        val out = MarkerMath.expand(markers, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31))
        assertTrue(out.isEmpty()) // 2022 不在区间
        val inRange = MarkerMath.expand(markers, LocalDate.of(2022, 1, 1), LocalDate.of(2022, 12, 31))
        assertEquals("2022-03-01", inRange.single().date)
        assertEquals(0, inRange.single().anniversaryCount)
    }

    @Test
    fun `平年 02-29 对齐 02-28 并标 approximate（不推到 3 月）`() {
        val markers = listOf(
            CalendarMarker("mk_3", "闰日生日", "2024-02-29", 2024, "birthday"),
        )
        val out = MarkerMath.expand(markers, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28))
        assertEquals("2026-02-28", out.single().date)
        assertEquals(true, out.single().approximate)
    }

    @Test
    fun `闰年 02-29 原样命中、不标 approximate`() {
        val markers = listOf(
            CalendarMarker("mk_4", "闰日生日", "2024-02-29", 2024, "birthday"),
        )
        val out = MarkerMath.expand(markers, LocalDate.of(2028, 2, 1), LocalDate.of(2028, 2, 29))
        assertEquals("2028-02-29", out.single().date)
        assertNull(out.single().approximate)
    }

    @Test
    fun `农历标记 ignoreLeap：对齐平月，2026 中秋 2026-09-25`() {
        val markers = listOf(
            CalendarMarker("mk_5", "中秋生日", "1990-08-15", 1990, "birthday", isLunar = true),
        )
        val out = MarkerMath.expand(markers, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31))
        assertEquals(1, out.size)
        val m = out.single()
        assertEquals("2026-09-25", m.date) // 2026 年中秋（官方历表事实）
        assertEquals(36, m.anniversaryCount) // 按农历年 2026 − 1990
        assertEquals(37, m.ordinalCount)
        assertEquals(true, m.isLunar)
        assertNull(m.approximate)
    }

    @Test
    fun `农历标记 strictLeap（闰月源）：平年不触发、闰年触发`() {
        // 2025 年闰六月（官方历表事实）。找下一个闰六月年做触发年断言。
        val leapYear = (2026..2100).first { LunarMath.leapMonthOf(it) == 6 }
        val leapSrc = listOf(
            CalendarMarker(
                "mk_6", "闰六月生日", "2025-闰6-05", 2025, "birthday",
                isLunar = true, leapPolicy = "strictLeap",
            ),
        )
        // 平年（2026 无闰六月）：不产生实例
        assertTrue(
            MarkerMath.expand(leapSrc, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)).isEmpty(),
        )
        // 闰年：触发且走闰月
        val out = MarkerMath.expand(leapSrc, LocalDate.of(leapYear, 1, 1), LocalDate.of(leapYear, 12, 31))
        assertEquals(1, out.size)
        assertEquals(leapYear - 2025, out.single().anniversaryCount)
    }

    @Test
    fun `农历标记 followRegular（闰月源）：平年回落平月并标 approximate`() {
        val src = listOf(
            CalendarMarker(
                "mk_7", "闰六月生日", "2025-闰6-05", 2025, "birthday",
                isLunar = true, leapPolicy = "followRegular",
            ),
        )
        val out = MarkerMath.expand(src, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31))
        assertEquals(1, out.size) // 平年仍触发
        assertEquals(true, out.single().approximate) // 但显式标 approximate
        assertEquals(0, LunarMath.leapMonthOf(2026)) // 2026 确无闰六月（对账）
    }

    @Test
    fun `农历标记解析失败 lunarParseError 条目（不静默按公历算也不静默丢）`() {
        val src = listOf(
            CalendarMarker("mk_8", "坏数据", "not-a-date", 2020, "anniversary", isLunar = true),
        )
        val out = MarkerMath.expand(src, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31))
        assertEquals(true, out.single().lunarParseError)
        assertNull(out.single().date)
    }

    // ---------------- 月网格（恒定 42 格） ----------------

    private fun grid(firstDayOfWeek: Int = 1, expanded: List<MarkerInstance> = emptyList()) =
        MarkerMath.monthGrid(2026, 10, firstDayOfWeek, CnHolidayProvider.cnHolidayBundled, expanded)

    private fun cellOf(cells: List<DayCell>, date: String) =
        cells.first { it.date == date }

    @Test
    fun `2026 年 10 月：42 格 + firstDayOfWeek=1（周一）列起始`() {
        val cells = grid()
        assertEquals(42, cells.size)
        // 2026-10-01 是周四 → 周一为首列时前面填 3 格（9/28~9/30）
        assertEquals("2026-09-28", cells.first().date)
        assertFalse(cells.first().isCurrentMonth)
        assertEquals("2026-10-01", cells.first { it.isCurrentMonth }.date)
    }

    @Test
    fun `firstDayOfWeek=7（周日）列起始平移一格`() {
        val mon = grid(1)
        val sun = grid(7)
        assertEquals("2026-09-27", sun.first().date)
        assertTrue(sun.first().date != mon.first().date)
        assertEquals(42, sun.size)
    }

    @Test
    fun `国庆月 badge：假日 调休补班 节气 普通日`() {
        val cells = grid()
        assertEquals("holiday", cellOf(cells, "2026-10-01").badge)
        assertFalse(cellOf(cells, "2026-10-01").isWorkday)
        assertEquals("adjusted_workday", cellOf(cells, "2026-10-10").badge) // 调休补班
        assertTrue(cellOf(cells, "2026-10-10").isWorkday)
        assertEquals("solar_term", cellOf(cells, "2026-10-08").badge) // 假后首个工作日，恰逢寒露
        assertEquals("寒露", cellOf(cells, "2026-10-08").solarTerm)
        assertTrue(cellOf(cells, "2026-10-08").isWorkday)
        assertFalse(cellOf(cells, "2026-10-11").isWorkday) // 假后周日
        assertEquals("none", cellOf(cells, "2026-10-12").badge) // 真普通日（无假无节气）
        assertTrue(cellOf(cells, "2026-10-12").isWorkday)
        // 农历角标：2026-10-01 = 农历八月廿一（中秋 2026-09-25 + 6 天）
        assertEquals("廿一", cellOf(cells, "2026-10-01").lunar)
    }

    @Test
    fun `markerCount 计入当日展开实例`() {
        val expanded = listOf(
            MarkerInstance("a", "t1", "anniversary", date = "2026-10-19"),
            MarkerInstance("b", "t2", "anniversary", date = "2026-10-19"),
        )
        val cells = grid(expanded = expanded)
        assertEquals(2, cellOf(cells, "2026-10-19").markerCount)
    }

    @Test
    fun `holidayTableVersion 随表透出`() {
        val cells = grid()
        assertTrue(cells.isNotEmpty())
        assertEquals("cn-2026.1", CnHolidayProvider.cnHolidayBundled.version)
        assertNotNull(defaultHolidays.version)
    }
}
