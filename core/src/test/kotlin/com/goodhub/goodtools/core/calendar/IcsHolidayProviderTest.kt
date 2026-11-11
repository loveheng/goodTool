// IcsHolidayProvider 回归测试：从 YangH9 风格 ICS 复现「假期被误判为补班」的 bug。
// 移植自 test/ics_holiday_provider_test.dart。
//
// 关键结构：每个假期事件（SUMMARY 含『假期』）的 DESCRIPTION 都会列出补班安排
// （如「9月28日、10月11日上班」含『班』），而补班事件（SUMMARY 含『补班』）独立存在。
// 分类必须只看 SUMMARY（标题），否则『班』会命中整个国庆 / 劳动节假期，误判为 workday。
package com.goodhub.goodtools.core.calendar

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 事件源桩：返回 YangH9 风格的事件——假期事件描述里带『上班』补班说明。 */
private class YangH9Feeds : CalendarFeedProvider {
    override fun query(
        rangeStart: String,
        rangeEnd: String,
        timezone: String?,
        feedIds: List<String>?,
        includeSystem: Boolean,
    ): CalendarQueryResult {
        val makeup = "9月28日（周日）、10月11日（周六）上班。"
        val makeup51 = "4月27日（周日）上班。"
        return CalendarQueryResult(
            listOf(
                // 国庆假期（描述含『上班』）
                CalendarEvent(
                    uid = "g1",
                    title = "「国庆节、中秋节 假期」 第1天/共8天",
                    start = "2026-10-01",
                    end = "2026-10-02",
                    description = "六、国庆节、中秋节：10月1日至8日放假调休，共8天。$makeup",
                ),
                CalendarEvent(
                    uid = "g2",
                    title = "「国庆节、中秋节 假期」 第8天/共8天",
                    start = "2026-10-08",
                    end = "2026-10-09",
                    description = "六、国庆节、中秋节：10月1日至8日放假调休，共8天。$makeup",
                ),
                // 国庆补班（独立事件）
                CalendarEvent(
                    uid = "g3",
                    title = "「国庆节、中秋节 补班」 第1天/共2天",
                    start = "2026-09-28",
                    end = "2026-09-28",
                    description = "六、国庆节、中秋节：10月1日至8日放假调休，共8天。$makeup",
                ),
                // 劳动节假期（描述含『上班』）
                CalendarEvent(
                    uid = "l1",
                    title = "「劳动节 假期」 第1天/共5天",
                    start = "2026-05-01",
                    end = "2026-05-02",
                    description = "四、劳动节：5月1日至5日放假调休，共5天。$makeup51",
                ),
                CalendarEvent(
                    uid = "l2",
                    title = "「劳动节 补班」 第1天/共1天",
                    start = "2026-04-27",
                    end = "2026-04-27",
                    description = "四、劳动节：5月1日至5日放假调休，共5天。$makeup51",
                ),
            ),
        )
    }

    override fun feeds(): List<CalendarFeed> = emptyList()

    override fun refresh(feedId: String?): Int = 0
}

class IcsHolidayProviderTest {

    @Test
    fun `假期事件（描述含「上班」）判为 holiday，不误判为 workday`() {
        val p = IcsHolidayProvider(YangH9Feeds())
        p.warm()
        val holiday = p.between("2026-10-01", "2026-10-08")
        assertTrue(holiday.isNotEmpty())
        for (e in holiday) {
            assertEquals("holiday", e.type, "${e.date} ${e.name} 不应是补班")
        }
    }

    @Test
    fun `补班事件判为 workday`() {
        val p = IcsHolidayProvider(YangH9Feeds())
        p.warm()
        assertEquals("workday", p.between("2026-09-28", "2026-09-28").single().type)
        assertEquals("workday", p.between("2026-04-27", "2026-04-27").single().type)
    }

    @Test
    fun `劳动节假期（描述含「上班」）不被误判为 workday`() {
        val p = IcsHolidayProvider(YangH9Feeds())
        p.warm()
        assertEquals("holiday", p.between("2026-05-01", "2026-05-01").single().type)
    }
}
