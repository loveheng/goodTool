// P2-③ 农历引擎与表达式消歧测试（移植自 test/lunar_math_test.dart
// 「LunarMath 双向换算」+「ResolveExpression 表达式族」组；
// 工具面组 calendar_resolve_date 随模块 #8 移植）。
//
// 测试事实来源（勿凭记忆改动）：2026 春节 = 2026-02-17；2026 中秋 = 2026-09-25；
// 2027 中秋 = 2027-09-15；2026 清明 = 2026-04-05；2025 年闰六月（初一 2025-07-25）；
// 2026 年寒露 = 2026-10-08；2026-10-01 = 农历八月廿一。
package com.goodhub.goodtools.core.calendar

import java.time.LocalDate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LunarMathTest {

    // ---------------- LunarMath 双向换算 ----------------

    @Test
    fun `公历转农历：2026-09-25 = 八月十五（中秋）`() {
        val info = LunarMath.describe(LocalDate.of(2026, 9, 25))
        assertEquals(2026, info.lunarYear)
        assertEquals(8, info.lunarMonth)
        assertEquals(15, info.lunarDay)
        assertFalse(info.isLeapMonth)
        assertEquals("八", info.monthText)
        assertEquals("十五", info.dayText)
        assertEquals("十五", info.label) // 非初一显示日
        assertEquals("2026年八月十五", info.fullText)
    }

    @Test
    fun `角标惯例：初一显示月名（2026-02-17 春节 正月）`() {
        val info = LunarMath.describe(LocalDate.of(2026, 2, 17))
        assertEquals(1, info.lunarDay)
        assertEquals("正月", info.label)
    }

    @Test
    fun `节气：2026-10-08 = 寒露；非节气日为空串`() {
        assertEquals("寒露", LunarMath.solarTermOf(LocalDate.of(2026, 10, 8)))
        assertEquals("", LunarMath.solarTermOf(LocalDate.of(2026, 10, 9)))
    }

    @Test
    fun `节气表：2026 年清明 = 2026-04-05（key 拼音归一后按中文名查）`() {
        val table = LunarMath.jieQiTableOfYear(2026)
        assertEquals(LocalDate.of(2026, 4, 5), table["清明"])
        assertFalse(table.containsKey("DA_XUE")) // 拼音 key 已归一
        assertTrue(table.containsKey("大雪"))
    }

    @Test
    fun `农历转公历：2026 八月十五 2026-09-25；闰六月初一（2025）2025-07-25`() {
        assertEquals(LocalDate.of(2026, 9, 25), LunarMath.lunarToSolar(2026, 8, 15))
        assertEquals(LocalDate.of(2025, 7, 25), LunarMath.lunarToSolar(2025, 6, 1, isLeapMonth = true))
    }

    @Test
    fun `闰月查询：2025 有闰六月，2026 无闰月`() {
        assertEquals(6, LunarMath.leapMonthOf(2025))
        assertEquals(0, LunarMath.leapMonthOf(2026))
    }

    @Test
    fun `非法农历日 fail-closed：不 clamp 不伪造`() {
        // 2026 无闰六月
        assertThrows(LunarMathException::class.java) { LunarMath.lunarToSolar(2026, 6, 1, true) }
        // 月 / 日越界
        assertThrows(LunarMathException::class.java) { LunarMath.lunarToSolar(2026, 13, 1) }
        assertThrows(LunarMathException::class.java) { LunarMath.lunarToSolar(2026, 1, 0) }
    }

    // ---------------- ResolveExpression 表达式族 ----------------

    private val base = LocalDate.of(2026, 10, 20) // 周二

    @Test
    fun `lunar 平月与闰月表达式`() {
        val r = ResolveExpression.resolve("lunar:2026-08-15")
        assertEquals(LocalDate.of(2026, 9, 25), r.date)
        assertTrue(r.description.contains("2026"))
        val leap = ResolveExpression.resolve("lunar:2025-闰6-01")
        assertEquals(LocalDate.of(2025, 7, 25), leap.date)
    }

    @Test
    fun `lunar 非法农历日 抛 LunarMathException（不 clamp）`() {
        // 底层抛 LunarMathException，工具层统一转 INVALID_ARGUMENT（见工具面组）。
        assertThrows(LunarMathException::class.java) {
            ResolveExpression.resolve("lunar:2026-闰6-01")
        }
    }

    @Test
    fun `today todayN 须 baseDate`() {
        assertEquals(base, ResolveExpression.resolve("today", baseDate = base).date)
        assertEquals(LocalDate.of(2026, 10, 23), ResolveExpression.resolve("today+3", baseDate = base).date)
        assertEquals(LocalDate.of(2026, 10, 13), ResolveExpression.resolve("today-7", baseDate = base).date)
        assertThrows(ResolveException::class.java) { ResolveExpression.resolve("today+3") }
    }

    @Test
    fun `next_weekday 严格下一个（含跨周、不含当天）`() {
        // 2026-10-20 周二 → 下一个周五 10-23
        assertEquals(LocalDate.of(2026, 10, 23), ResolveExpression.resolve("next_friday", baseDate = base).date)
        // 当天就是周二：next_tuesday 跳到下周二 10-27
        assertEquals(LocalDate.of(2026, 10, 27), ResolveExpression.resolve("next_tuesday", baseDate = base).date)
    }

    @Test
    fun `q1~q4_start：baseDate 所在年`() {
        assertEquals(LocalDate.of(2026, 10, 1), ResolveExpression.resolve("q4_start", baseDate = base).date)
        assertEquals(LocalDate.of(2026, 1, 1), ResolveExpression.resolve("q1_start", baseDate = base).date)
    }

    @Test
    fun `节日别名：农历节（中秋）公历节（国庆）节气节（清明）`() {
        assertEquals(LocalDate.of(2027, 9, 15), ResolveExpression.resolve("mid_autumn:2027").date)
        assertEquals(LocalDate.of(2026, 10, 1), ResolveExpression.resolve("national_day:2026").date)
        assertEquals(LocalDate.of(2026, 4, 5), ResolveExpression.resolve("qingming:2026").date)
        // 不带年份须 baseDate
        assertEquals(LocalDate.of(2026, 9, 25), ResolveExpression.resolve("mid_autumn", baseDate = base).date)
        assertThrows(ResolveException::class.java) { ResolveExpression.resolve("mid_autumn") }
    }

    @Test
    fun `未知别名 INVALID_ARGUMENT 且 suggestion 枚举可用别名`() {
        val e = assertThrows(ResolveException::class.java) {
            ResolveExpression.resolve("not_a_festival")
        }
        assertEquals("INVALID_ARGUMENT", e.code)
        assertTrue(e.suggestion!!.contains("mid_autumn"))
    }
}
