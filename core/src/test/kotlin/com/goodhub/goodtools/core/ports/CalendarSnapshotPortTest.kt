// 快照端口回归：事件/标记类型化投影、脱敏、warnings 透出与 fail-closed。
package com.goodhub.goodtools.core.ports

import com.goodhub.goodtools.core.calendar.CalendarErr
import com.goodhub.goodtools.core.calendar.CalendarFeed
import com.goodhub.goodtools.core.calendar.CalendarFeedException
import com.goodhub.goodtools.core.calendar.CalendarFeedProvider
import com.goodhub.goodtools.core.calendar.CalendarQueryResult
import com.goodhub.goodtools.core.calendar.CompositeCalendarProvider
import com.goodhub.goodtools.core.calendar.NullCalendarFeedProvider
import com.goodhub.goodtools.core.calendar.SystemCalendarPort
import com.goodhub.goodtools.core.calendar.SystemCalendarRawEvent
import com.goodhub.goodtools.core.service.InMemoryMarkerStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CalendarSnapshotPortTest {

    private class EmptyIcs : CalendarFeedProvider {
        override fun query(
            rangeStart: String,
            rangeEnd: String,
            timezone: String?,
            feedIds: List<String>?,
            includeSystem: Boolean,
        ): CalendarQueryResult = CalendarQueryResult(emptyList())

        override fun feeds(): List<CalendarFeed> = emptyList()
        override fun refresh(feedId: String?): Int = 0
    }

    private class FakeSystem(
        private val error: CalendarFeedException? = null,
        private val allDay: Boolean = false,
    ) : SystemCalendarPort {
        override fun readEvents(rangeStart: String, rangeEnd: String): List<SystemCalendarRawEvent> {
            if (error != null) throw error
            return listOf(
                SystemCalendarRawEvent(
                    uid = "42",
                    calendarName = "个人",
                    title = "牙医预约",
                    start = if (allDay) "2026-10-01" else "2026-10-01T14:00:00+08:00",
                    end = if (allDay) "2026-10-01" else "2026-10-01T15:00:00+08:00",
                    isAllDay = allDay,
                    location = "门诊部 13800138000",
                    description = "带医保卡 doctor@example.com",
                ),
            )
        }
    }

    private fun port(
        system: SystemCalendarPort? = FakeSystem(),
        withMarker: Boolean = true,
    ): CalendarSnapshotPort {
        val markers = InMemoryMarkerStore()
        if (withMarker) {
            markers.addMarker(
                originalDate = "2018-10-19",
                title = "纪念日",
                category = "milestone",
            )
        }
        return CalendarSnapshotPort(
            feeds = CompositeCalendarProvider(EmptyIcs(), system = system, maskPiiEnabled = { true }),
            markers = markers,
        )
    }

    @Test
    fun `快照回事件标记与脱敏后的位置`() {
        val view = port().snapshot("2026-10-01")
        assertNull(view.errorCode)
        assertEquals(1, view.events.size)
        assertEquals("牙医预约", view.events.first().title)
        assertEquals("system", view.events.first().source)
        assertEquals("个人", view.events.first().feedName)
        assertTrue(view.events.first().location!!.contains("已隐藏"))
        assertEquals("14:00", view.events.first().timeText)
        assertEquals(1, view.markers.size)
        assertEquals("纪念日", view.markers.first().title)
    }

    @Test
    fun `全天事件时间串归一`() {
        val view = port(system = FakeSystem(allDay = true)).snapshot("2026-10-01")
        assertEquals("全天", view.events.first().timeText)
    }

    @Test
    fun `系统日历缺权限出 warnings 且仍回标记`() {
        val view = port(
            system = FakeSystem(
                error = CalendarFeedException(CalendarErr.permissionDenied, "READ_CALENDAR 未授权"),
            ),
        ).snapshot("2026-10-01")
        assertTrue(view.warnings.single().contains(CalendarErr.permissionDenied))
        assertTrue(view.events.isEmpty())
        assertEquals(1, view.markers.size)
    }

    @Test
    fun `系统源未注入出 sourceUnavailable warning`() {
        val view = port(system = null).snapshot("2026-10-01")
        assertTrue(view.warnings.single().contains(CalendarErr.sourceUnavailable))
    }

    @Test
    fun `非法日期回结构化错误不查源`() {
        val view = port().snapshot("bad-date")
        assertEquals("ERR_INVALID_ARGUMENT", view.errorCode)
        assertTrue(view.events.isEmpty())
    }

    @Test
    fun `源层异常转类型化错误不返回空列表假装成功`() {
        val markers = InMemoryMarkerStore()
        val bare = CalendarSnapshotPort(NullCalendarFeedProvider(), markers)
        val view = bare.snapshot("2026-10-01")
        assertEquals(CalendarErr.sourceUnavailable, view.errorCode)
        assertTrue(view.events.isEmpty())
    }

    // ---- feedsList（S1 订阅源卡读面）----

    private class FeedsIcs(private val feeds: List<CalendarFeed>) : CalendarFeedProvider {
        override fun query(
            rangeStart: String,
            rangeEnd: String,
            timezone: String?,
            feedIds: List<String>?,
            includeSystem: Boolean,
        ): CalendarQueryResult = CalendarQueryResult(emptyList())

        override fun feeds(): List<CalendarFeed> = feeds
        override fun refresh(feedId: String?): Int = 0
    }

    private fun portWithFeeds(ics: CalendarFeedProvider): CalendarSnapshotPort =
        CalendarSnapshotPort(
            feeds = CompositeCalendarProvider(ics, system = FakeSystem(), maskPiiEnabled = { true }),
            markers = InMemoryMarkerStore(),
        )

    @Test
    fun `feedsList 透出订阅源类型化字段含上次同步`() {
        val ics = FeedsIcs(
            listOf(
                CalendarFeed(
                    id = "feed_a1",
                    name = "工作日历",
                    url = "https://cal.example/work.ics",
                    refreshMin = 720,
                    lastSyncTime = "2026-11-11T08:00:00Z",
                    status = "ok",
                ),
            ),
        )
        val feeds = portWithFeeds(ics).feedsList()
        assertEquals(1, feeds.size)
        val f = feeds.single()
        assertEquals("feed_a1", f.id)
        assertEquals("工作日历", f.name)
        assertEquals("https://cal.example/work.ics", f.url)
        assertEquals(720, f.refreshMin)
        assertEquals("2026-11-11T08:00:00Z", f.lastSyncTime)
        assertEquals("ok", f.status)
    }

    @Test
    fun `feedsList 空订阅回空列表`() {
        assertTrue(portWithFeeds(EmptyIcs()).feedsList().isEmpty())
    }

    // ---- monthOverview（L6 告警行月总览数据面）----

    @Test
    fun `monthOverview 聚合当月 warnings 与计数`() {
        val view = port(
            system = FakeSystem(
                error = CalendarFeedException(CalendarErr.permissionDenied, "READ_CALENDAR 未授权"),
            ),
        ).monthOverview(2026, 10)
        assertNull(view.errorCode)
        assertTrue(view.warnings.single().contains(CalendarErr.permissionDenied))
        assertEquals(0, view.eventCount)
        // 标记「纪念日」isAnnual 默认 true，按年复发落入 2026-10 → 计入
        assertEquals(1, view.markerCount)
    }

    @Test
    fun `monthOverview 计入当月事件与标记`() {
        val view = port().monthOverview(2026, 10)
        assertNull(view.errorCode)
        assertTrue(view.warnings.isEmpty())
        assertEquals(1, view.eventCount)
        assertEquals(1, view.markerCount)
    }

    @Test
    fun `monthOverview 重复 warnings 去重保序`() {
        // 同一 warning 在 query 内只出现一次（单子源）；此处验证多日区间聚合不去重错序：
        // 权限 denied warning 跨月查询仍只一条
        val view = port(
            system = FakeSystem(
                error = CalendarFeedException(CalendarErr.permissionDenied, "READ_CALENDAR 未授权"),
            ),
        ).monthOverview(2026, 10)
        assertEquals(1, view.warnings.size)
    }

    @Test
    fun `monthOverview 非法月份回结构化错误不查源`() {
        val view = port().monthOverview(2026, 13)
        assertEquals("ERR_INVALID_ARGUMENT", view.errorCode)
        assertTrue(view.warnings.isEmpty())
    }

    @Test
    fun `monthOverview 源层异常转类型化错误不返回空警告假装成功`() {
        val bare = CalendarSnapshotPort(NullCalendarFeedProvider(), InMemoryMarkerStore())
        val view = bare.monthOverview(2026, 10)
        assertEquals(CalendarErr.sourceUnavailable, view.errorCode)
    }
}
