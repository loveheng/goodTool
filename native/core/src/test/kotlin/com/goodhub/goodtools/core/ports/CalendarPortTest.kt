// 日历端口移植测试：离线事实（农历 / 节气 / 休班）与 42 格月网格。
package com.goodhub.goodtools.core.ports

import com.goodhub.goodtools.core.calendar.CnHolidayProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CalendarPortTest {
    private val port = CalendarPort()

    @Test
    fun `国庆首日回法定假与节假日名`() {
        val facts = port.dayFacts("2026-10-01")
        assertTrue(facts.isHoliday)
        assertNotNull(facts.holidayName)
    }

    @Test
    fun `寒露节气优先占农历角标`() {
        val facts = port.dayFacts("2026-10-08")
        assertEquals("寒露", facts.solarTerm)
        assertEquals("寒露", facts.lunarLabel)
    }

    @Test
    fun `中秋日回农历十五角标`() {
        val facts = port.dayFacts("2026-09-25")
        assertEquals("十五", facts.lunarLabel)
    }

    @Test
    fun `非法日期回空事实不抛`() {
        val facts = port.dayFacts("bad-date")
        assertEquals("", facts.lunarLabel)
        assertEquals(DayKind.normal, facts.kind)
    }

    @Test
    fun `调休补班日回 workday`() {
        val workday = CnHolidayProvider.cnHolidayBundled
            .between("2026-01-01", "2026-12-31")
            .first { it.type == "workday" }
        val facts = port.dayFacts(workday.date)
        assertTrue(facts.isWorkday)
        assertEquals(workday.name, facts.holidayName)
    }

    @Test
    fun `整月事实按自然天数`() {
        assertEquals(31, port.monthFacts(2026, 10).size)
        assertEquals(28, port.monthFacts(2026, 2).size)
    }

    @Test
    fun `非法月份回空列表`() {
        assertTrue(port.monthFacts(2026, 13).isEmpty())
    }

    @Test
    fun `月网格恒定 42 格且周一起始于上月`() {
        val cells = port.monthGrid(2026, 10)
        assertEquals(42, cells.size)
        assertEquals("2026-09-28", cells.first().date)
        assertEquals(28, cells.first().dayOfMonth)
    }

    @Test
    fun `月网格当月格与休班标记`() {
        val cells = port.monthGrid(2026, 10)
        val national = cells.first { it.date == "2026-10-01" }
        assertTrue(national.isCurrentMonth)
        assertEquals(DayKind.holiday, national.kind)
        assertEquals("holiday", national.badge)
    }
}
