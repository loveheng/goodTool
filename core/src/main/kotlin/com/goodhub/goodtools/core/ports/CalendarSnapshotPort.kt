// 日历当日快照端口（移植自 lib/ui_ports/calendar_port.dart 的 snapshot 纯函数部分，
// 事件 / 标记 / warnings 全部类型化，UI 不碰内核 Map、不消费 MCP 文本信封）。
// 纯 JVM，可 headless 单测；区间总览与权限申请端口属后续面，不进本端口。
package com.goodhub.goodtools.core.ports

import com.goodhub.goodtools.core.calendar.CalendarEvent
import com.goodhub.goodtools.core.calendar.CalendarFeedException
import com.goodhub.goodtools.core.calendar.CalendarFeedProvider
import com.goodhub.goodtools.core.calendar.CalendarMarker
import com.goodhub.goodtools.core.calendar.CalendarMarkerStore
import com.goodhub.goodtools.core.calendar.DateMath
import com.goodhub.goodtools.core.calendar.K_SYSTEM_CALENDAR_FEED_ID

/** 事件只读视图（时间串已按全天 / 定时归一，UI 不二次解析）。 */
data class EventView(
    val title: String,
    val start: String,
    val end: String,
    val isAllDay: Boolean,
    val source: String,
    val feedName: String?,
    val location: String?,
    val description: String?,
) {
    val timeText: String
        get() = when {
            isAllDay -> "全天"
            start.contains('T') -> start.substringAfter('T').take(5)
            else -> start
        }
}

/** 重要标记只读视图。 */
data class MarkerView(
    val id: String,
    val title: String,
    val originalDate: String,
    val category: String,
    val isAnnual: Boolean,
    val isLunar: Boolean,
)

/** 当日快照：事件 + 标记 + 子源 warnings（机器码前置），失败带结构化错误。 */
data class CalendarSnapshotView(
    val date: String,
    val events: List<EventView> = emptyList(),
    val markers: List<MarkerView> = emptyList(),
    val warnings: List<String> = emptyList(),
    val errorCode: String? = null,
    val message: String? = null,
)

/** 逐日密度视图（月格/年格点渲染的数据面）：事件与标记计数。 */
data class DayDensityView(
    val date: String,
    val eventCount: Int = 0,
    val markerCount: Int = 0,
) {
    val total: Int get() = eventCount + markerCount
}

/** 订阅源只读视图（设置页 S1 订阅源卡数据面，含上次同步与子源状态）。 */
data class FeedView(
    val id: String,
    val name: String,
    val url: String,
    val refreshMin: Int,
    val lastSyncTime: String?,
    val status: String,
)

/** 月总览视图（L6 告警行数据面）：当月子源 warnings 聚合 + 事件/标记计数。 */
data class MonthOverviewView(
    val year: Int,
    val month: Int,
    val warnings: List<String> = emptyList(),
    val eventCount: Int = 0,
    val markerCount: Int = 0,
    val errorCode: String? = null,
    val message: String? = null,
)

class CalendarSnapshotPort(
    private val feeds: CalendarFeedProvider,
    private val markers: CalendarMarkerStore,
) {
    fun snapshot(date: String): CalendarSnapshotView {
        if (DateMath.parseDate(date) == null) {
            return CalendarSnapshotView(
                date = date,
                errorCode = "ERR_INVALID_ARGUMENT",
                message = "日期须为 YYYY-MM-DD：$date",
            )
        }
        return try {
            val result = feeds.query(rangeStart = date, rangeEnd = date, includeSystem = true)
            val markerList = markers.list(rangeStart = date, rangeEnd = date)
            CalendarSnapshotView(
                date = date,
                events = result.events.map { it.toView() },
                markers = markerList.map { it.toView() },
                warnings = result.warnings.map { w ->
                    val code = w["code"]?.toString() ?: "ERR_CALENDAR_UNKNOWN"
                    val message = w["message"]?.toString() ?: ""
                    "$code：$message"
                },
            )
        } catch (e: CalendarFeedException) {
            // 源层失败转类型化错误视图（fail-visible），不返回空列表假装「查到了但没有」。
            CalendarSnapshotView(date = date, errorCode = e.code, message = e.message)
        }
    }

    /**
     * 区间逐日密度（月格/年格点渲染数据面）：事件按其覆盖的每一天计数
     * （跨日事件裁进区间逐日计入），标记按 originalDate 计入。
     * 源层失败不抛——warnings 语义与 [snapshot] 一致，密度为只读弱依赖。
     */
    fun density(rangeStart: String, rangeEnd: String): List<DayDensityView> {
        val start = DateMath.parseDate(rangeStart)
            ?: throw IllegalArgumentException("rangeStart 须为 YYYY-MM-DD：$rangeStart")
        val end = DateMath.parseDate(rangeEnd)
            ?: throw IllegalArgumentException("rangeEnd 须为 YYYY-MM-DD：$rangeEnd")
        val result = try {
            feeds.query(rangeStart = rangeStart, rangeEnd = rangeEnd, includeSystem = true)
        } catch (e: CalendarFeedException) {
            // 源层整体失败：密度按空表呈现（fail-closed 不编造），不阻断离线信息层。
            return emptyList()
        }
        val markerList = try {
            markers.list(rangeStart = rangeStart, rangeEnd = rangeEnd)
        } catch (e: Exception) {
            emptyList()
        }
        val counts = LinkedHashMap<String, IntArray>()
        fun bucket(date: String): IntArray? {
            if (date < rangeStart || date > rangeEnd) return null
            return counts.getOrPut(date) { IntArray(2) }
        }
        for (event in result.events) {
            val startDate = event.start.take(10)
            val endDate = (event.end.takeIf { it.isNotBlank() } ?: event.start).take(10)
            var cursor = DateMath.parseDate(startDate) ?: continue
            val last = DateMath.parseDate(endDate) ?: continue
            // 跨日事件逐日计入，裁进查询区间；防御性上限 31 天防坏数据刷屏。
            var span = 0
            while (cursor <= last && span < 31) {
                bucket(cursor.toString())?.run { this[0] += 1 }
                cursor = cursor.plusDays(1)
                span++
            }
        }
        for (marker in markerList) {
            bucket(marker.originalDate)?.run { this[1] += 1 }
        }
        // 补齐区间内零密度日期（调用方按日期查表无需判空）。
        val out = ArrayList<DayDensityView>()
        var cursor = start
        while (cursor <= end) {
            val key = cursor.toString()
            val c = counts[key]
            out.add(DayDensityView(key, c?.get(0) ?: 0, c?.get(1) ?: 0))
            cursor = cursor.plusDays(1)
        }
        return out
    }

    /** 订阅源列表（S1 设置卡读面）：仅 ICS 订阅源（system 伪源非可订阅项，过滤），
     *  类型化透出 [CalendarFeed] 字段（含上次同步）。 */
    fun feedsList(): List<FeedView> = feeds.feeds()
        .filter { it.id != K_SYSTEM_CALENDAR_FEED_ID }
        .map { f ->
            FeedView(
                id = f.id,
                name = f.name,
                url = f.url,
                refreshMin = f.refreshMin,
                lastSyncTime = f.lastSyncTime,
                status = f.status,
            )
        }

    /**
     * 月总览（L6 告警行数据面）：当月子源 warnings 聚合（去重保序）+ 事件/标记计数。
     * 三态由 UI 派生：errorCode != null → 错误态；无警告且计数为 0 → 空态。
     */
    fun monthOverview(year: Int, month: Int): MonthOverviewView {
        if (year !in 1..9999 || month !in 1..12) {
            return MonthOverviewView(
                year = year,
                month = month,
                errorCode = "ERR_INVALID_ARGUMENT",
                message = "月份须为 year 1..9999 与 month 1..12：$year-$month",
            )
        }
        val start = java.time.LocalDate.of(year, month, 1)
        val end = start.withDayOfMonth(start.lengthOfMonth())
        return try {
            val result = feeds.query(
                rangeStart = start.toString(),
                rangeEnd = end.toString(),
                includeSystem = true,
            )
            val markerList = try {
                markers.list(rangeStart = start.toString(), rangeEnd = end.toString())
            } catch (_: Exception) {
                emptyList()
            }
            MonthOverviewView(
                year = year,
                month = month,
                warnings = LinkedHashSet(result.warnings.map { w ->
                    val code = w["code"]?.toString() ?: "ERR_CALENDAR_UNKNOWN"
                    val message = w["message"]?.toString() ?: ""
                    "$code：$message"
                }).toList(),
                eventCount = result.events.size,
                markerCount = markerList.size,
            )
        } catch (e: CalendarFeedException) {
            // 源层失败转类型化错误视图（fail-visible），不返回空警告假装「无告警」。
            MonthOverviewView(year = year, month = month, errorCode = e.code, message = e.message)
        }
    }

    private fun CalendarEvent.toView() = EventView(
        title = title,
        start = start,
        end = end,
        isAllDay = isAllDay,
        source = source,
        feedName = feedName,
        location = location,
        description = description,
    )

    private fun CalendarMarker.toView() = MarkerView(
        id = id,
        title = title,
        originalDate = originalDate,
        category = category,
        isAnnual = isAnnual,
        isLunar = isLunar,
    )
}
