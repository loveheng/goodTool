// 日历三级无限滚动索引数学单测：扁平换算 / 落定判定 / 年份块槽位（对齐 CalIndexMath 口径）。
package com.goodhub.goodtools

import java.time.LocalDate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CalIndexMathTest {

    private val today = LocalDate.of(2026, 11, 10)

    // ---- 扁平月索引 ----

    @Test
    fun `扁平索引往返换算`() {
        val flat = CalIndexMath.flatMonth(2026, 11)
        assertEquals(2026, CalIndexMath.yearOf(flat))
        assertEquals(11, CalIndexMath.monthOf(flat))
    }

    @Test
    fun `十二月滚入次年一月`() {
        val flat = CalIndexMath.flatMonth(2025, 12) + 1
        assertEquals(2026 to 1, CalIndexMath.yearOf(flat) to CalIndexMath.monthOf(flat))
    }

    @Test
    fun `一月回滚到上一年十二月`() {
        val flat = CalIndexMath.flatMonth(2026, 1) - 1
        assertEquals(2025 to 12, CalIndexMath.yearOf(flat) to CalIndexMath.monthOf(flat))
    }

    // ---- 列表槽位 ----

    @Test
    fun `今天槽位居中且往返一致`() {
        val center = CalIndexMath.centerItem(today)
        // 基月 = today 前整 100 年的 1 月 → 居中槽位 = 100 年的月数 + (本月-1)。
        assertEquals(CalIndexMath.SPAN_YEARS * 12 + (today.monthValue - 1), center)
        assertEquals(2026 to 11, CalIndexMath.yearMonthOfItem(center, today))
    }

    @Test
    fun `列表槽位跨年换算`() {
        val center = CalIndexMath.centerItem(today)
        // 下一个槽位 = 2026-12，再下一个 = 2027-01。
        assertEquals(2026 to 12, CalIndexMath.yearMonthOfItem(center + 1, today))
        assertEquals(2027 to 1, CalIndexMath.yearMonthOfItem(center + 2, today))
    }

    // ---- 落定判定 ----

    @Test
    fun `过半页落定下一格`() {
        assertEquals(1, CalIndexMath.settleShift(0.51))
    }

    @Test
    fun `恰半页未跨过停留本格`() {
        assertEquals(0, CalIndexMath.settleShift(0.5))
        assertEquals(0, CalIndexMath.settleShift(0.49))
        assertEquals(0, CalIndexMath.settleShift(0.0))
    }

    // ---- 年份块 ----

    @Test
    fun `块起始年按 12 年对齐`() {
        val start = CalIndexMath.blockStartYear(CalIndexMath.YEAR_BLOCK_COUNT / 2, today)
        assertTrue(start % CalIndexMath.BLOCK_YEARS == 0)
        assertEquals(start + 12, CalIndexMath.blockStartYear(CalIndexMath.YEAR_BLOCK_COUNT / 2 + 1, today))
    }

    @Test
    fun `块内行列映射连续覆盖 12 年`() {
        val start = 2020
        assertEquals(2020, CalIndexMath.blockYearAt(start, 0, 0))
        assertEquals(2022, CalIndexMath.blockYearAt(start, 0, 2))
        assertEquals(2023, CalIndexMath.blockYearAt(start, 1, 0))
        assertEquals(2031, CalIndexMath.blockYearAt(start, 3, 2))
    }

    @Test
    fun `年份块覆盖今天年份`() {
        val covered = (0 until CalIndexMath.YEAR_BLOCK_COUNT).any { i ->
            val s = CalIndexMath.blockStartYear(i, today)
            today.year in s until s + CalIndexMath.BLOCK_YEARS
        }
        assertTrue(covered)
    }
}
