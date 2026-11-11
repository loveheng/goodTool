// CompositeCalendarProvider（P2-⑦ source: system）单测：
// 双路合并 / D1 排序 / includeSystem 语义 / warnings 显式化 / 脱敏 / feeds 与 refresh 透传。
// 移植自 test/composite_calendar_provider_test.dart。
package com.goodhub.goodtools.core.calendar

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private class FakeIcs : CalendarFeedProvider {
    override fun query(
        rangeStart: String,
        rangeEnd: String,
        timezone: String?,
        feedIds: List<String>?,
        includeSystem: Boolean,
    ): CalendarQueryResult = CalendarQueryResult(
        listOf(
            CalendarEvent(
                uid = "f1:ics-1",
                title = "ICS 事件",
                start = "2026-10-02T09:00:00Z",
                end = "2026-10-02T10:00:00Z",
                source = "feed",
                feedId = "f1",
                feedName = "订阅源",
            ),
        ),
    )

    override fun feeds(): List<CalendarFeed> = listOf(
        CalendarFeed(id = "f1", name = "订阅源", url = "https://example.com/a.ics", refreshMin = 720),
    )

    override fun refresh(feedId: String?): Int = 1
}

private class FakeSystem(private val error: CalendarFeedException? = null) : SystemCalendarPort {
    var callCount = 0

    override fun readEvents(rangeStart: String, rangeEnd: String): List<SystemCalendarRawEvent> {
        callCount++
        error?.let { throw it }
        return listOf(
            SystemCalendarRawEvent(
                uid = "42",
                calendarName = "个人",
                title = "牙医预约",
                start = "2026-10-01T14:00:00+08:00",
                end = "2026-10-01T15:00:00+08:00",
                isAllDay = false,
                location = "门诊部 13800138000",
                description = "带医保卡 doctor@example.com",
            ),
        )
    }
}

class CompositeCalendarProviderTest {

    @Test
    fun `双路合并 + D1 排序（start → uid）+ G4 复合键`() {
        val p = CompositeCalendarProvider(FakeIcs(), system = FakeSystem())
        val r = p.query(rangeStart = "2026-10-01", rangeEnd = "2026-10-07")
        assertTrue(r.warnings.isEmpty())
        assertEquals(2, r.events.size)
        // 系统事件 10-01 14:00+08:00 = 10-01 06:00Z < ICS 10-02 09:00Z。
        assertEquals("system", r.events[0].source)
        assertEquals("个人", r.events[0].feedName)
        assertEquals("system:42:2026-10-01T14:00:00+08:00", r.events[0].uid)
        assertEquals("feed", r.events[1].source)
    }

    @Test
    fun `includeSystem=false：不查系统源（硬开关）`() {
        val sys = FakeSystem()
        val p = CompositeCalendarProvider(FakeIcs(), system = sys)
        val r = p.query(rangeStart = "2026-10-01", rangeEnd = "2026-10-07", includeSystem = false)
        assertEquals(0, sys.callCount)
        assertEquals(1, r.events.size)
        assertEquals("feed", r.events.single().source)
    }

    @Test
    fun `feedIds 显式点名（不含 system）= 不要系统源；含 system = 双路`() {
        val sys = FakeSystem()
        val p = CompositeCalendarProvider(FakeIcs(), system = sys)
        val only = p.query(rangeStart = "2026-10-01", rangeEnd = "2026-10-07", feedIds = listOf("f1"))
        assertEquals(0, sys.callCount)
        assertEquals(1, only.events.size)

        val both = p.query(
            rangeStart = "2026-10-01",
            rangeEnd = "2026-10-07",
            feedIds = listOf("f1", "system"),
        )
        assertEquals(1, sys.callCount)
        assertEquals(2, both.events.size)
    }

    @Test
    fun `系统源缺位（未注入）→ warnings 显式化，ICS 结果照常（不静默降级）`() {
        val p = CompositeCalendarProvider(FakeIcs())
        val r = p.query(rangeStart = "2026-10-01", rangeEnd = "2026-10-07")
        assertEquals(1, r.events.size)
        assertEquals(1, r.warnings.size)
        assertEquals(CalendarErr.sourceUnavailable, r.warnings.single()["code"])
        assertEquals("system", r.warnings.single()["source"])
    }

    @Test
    fun `系统源未授权 → warnings 携带 ERR_CALENDAR_PERMISSION，ICS 照常`() {
        val p = CompositeCalendarProvider(
            FakeIcs(),
            system = FakeSystem(
                error = CalendarFeedException(CalendarErr.permissionDenied, "READ_CALENDAR 未授权"),
            ),
        )
        val r = p.query(rangeStart = "2026-10-01", rangeEnd = "2026-10-07")
        assertEquals(1, r.events.size)
        assertEquals(CalendarErr.permissionDenied, r.warnings.single()["code"])
    }

    @Test
    fun `系统源未授权 + 自愈指引 → warning 透传 suggestion（缺省不出键）`() {
        val p = CompositeCalendarProvider(
            FakeIcs(),
            system = FakeSystem(
                error = CalendarFeedException(
                    CalendarErr.permissionDenied,
                    "READ_CALENDAR 未授权",
                    suggestion = "请在 App 日历页点「授予日历权限」",
                ),
            ),
        )
        val r = p.query(rangeStart = "2026-10-01", rangeEnd = "2026-10-07")
        assertTrue(r.warnings.single()["suggestion"].toString().contains("授予日历权限"))
        // 无 suggestion 的警告（如源未注入）不出该键——结构向后兼容。
        val p2 = CompositeCalendarProvider(FakeIcs())
        val r2 = p2.query(rangeStart = "2026-10-01", rangeEnd = "2026-10-07")
        assertFalse(r2.warnings.single().containsKey("suggestion"))
    }

    @Test
    fun `E 拍板脱敏：系统源 location・description 复用 maskPii`() {
        val p = CompositeCalendarProvider(FakeIcs(), system = FakeSystem())
        val r = p.query(rangeStart = "2026-10-01", rangeEnd = "2026-10-07")
        val sys = r.events.first { it.source == "system" }
        assertTrue(sys.location!!.contains("[已隐藏]"))
        assertFalse(sys.location.contains("13800138000"))
        assertTrue(sys.description!!.contains("[已隐藏]"))
        assertFalse(sys.description.contains("example.com"))
    }

    @Test
    fun `feeds()：port 注入时追加系统条目；缺位时只含 ICS`() {
        val withSys = CompositeCalendarProvider(FakeIcs(), system = FakeSystem())
        val feeds = withSys.feeds()
        assertTrue(feeds.map { it.id }.containsAll(listOf("f1", "system")))

        val withoutSys = CompositeCalendarProvider(FakeIcs())
        assertEquals(listOf("f1"), withoutSys.feeds().map { it.id })
    }

    @Test
    fun `refresh（system）返回 0（实时读取无刷新语义）；其余透传 ICS`() {
        val p = CompositeCalendarProvider(FakeIcs(), system = FakeSystem())
        assertEquals(0, p.refresh(feedId = "system"))
        assertEquals(1, p.refresh(feedId = "f1"))
        assertEquals(1, p.refresh())
    }
}
