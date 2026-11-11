// 系统日历平台实现（CalendarContract.Instances），移植自生产壳 SystemCalendarChannel.kt，
// 剥掉 MethodChannel 壳后直接实现 :core SystemCalendarPort（依赖反转，零 Flutter）。
// fail-closed：缺权限 / 查询异常一律抛 CalendarFeedException（CompositeCalendarProvider
// 只捕获此类型并转 warnings），绝不返回空列表假装「查到了但没有」。
package com.goodhub.goodtools

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import com.goodhub.goodtools.core.calendar.CalendarErr
import com.goodhub.goodtools.core.calendar.CalendarFeedException
import com.goodhub.goodtools.core.calendar.SystemCalendarPort
import com.goodhub.goodtools.core.calendar.SystemCalendarRawEvent
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class AndroidSystemCalendarPort(context: Context) : SystemCalendarPort {
    private val appContext = context.applicationContext

    override fun readEvents(rangeStart: String, rangeEnd: String): List<SystemCalendarRawEvent> {
        if (appContext.checkSelfPermission(Manifest.permission.READ_CALENDAR) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw CalendarFeedException(
                CalendarErr.permissionDenied,
                "READ_CALENDAR 未授权：请到系统设置授予日历权限",
                "在系统设置中授予日历读取权限后重试",
            )
        }
        val startMillis = parseLocalDayMillis(rangeStart)
            ?: throw CalendarFeedException(
                "ERR_INVALID_ARGUMENT",
                "rangeStart 须为 YYYY-MM-DD：$rangeStart",
            )
        val endMillisExclusive = (parseLocalDayMillis(rangeEnd)
            ?: throw CalendarFeedException(
                "ERR_INVALID_ARGUMENT",
                "rangeEnd 须为 YYYY-MM-DD：$rangeEnd",
            )) + DAY_MS

        // 调用方是 Binder / HTTP 工作线程，ContentProvider 查询同步执行不阻塞主线程。
        return try {
            val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            ContentUris.appendId(uri, startMillis)
            ContentUris.appendId(uri, endMillisExclusive)
            val projection = arrayOf(
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.EVENT_LOCATION,
                CalendarContract.Instances.DESCRIPTION,
                CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
            )
            val out = mutableListOf<SystemCalendarRawEvent>()
            appContext.contentResolver.query(
                uri.build(), projection, null, null,
                CalendarContract.Instances.BEGIN + " ASC",
            )?.use { c ->
                val iId = c.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_ID)
                val iTitle = c.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                val iBegin = c.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
                val iEnd = c.getColumnIndexOrThrow(CalendarContract.Instances.END)
                val iAllDay = c.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
                val iLoc = c.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_LOCATION)
                val iDesc = c.getColumnIndexOrThrow(CalendarContract.Instances.DESCRIPTION)
                val iCalName = c.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_DISPLAY_NAME)
                while (c.moveToNext()) {
                    val allDay = c.getInt(iAllDay) != 0
                    val begin = c.getLong(iBegin)
                    val end = c.getLong(iEnd)
                    out.add(
                        SystemCalendarRawEvent(
                            uid = c.getLong(iId).toString(),
                            calendarName = c.getString(iCalName) ?: "",
                            title = c.getString(iTitle) ?: "",
                            start = if (allDay) localDate(begin) else isoWithOffset(begin),
                            // 全天事件 END 是排他次日：回退 1ms 再取日期，避免末日跨到次日。
                            end = if (allDay) localDate(end - 1) else isoWithOffset(end),
                            isAllDay = allDay,
                            location = c.getString(iLoc),
                            description = c.getString(iDesc),
                        ),
                    )
                }
            }
            out
        } catch (e: SecurityException) {
            throw CalendarFeedException(
                CalendarErr.permissionDenied,
                "READ_CALENDAR 被拒：${e.message}",
                "在系统设置中授予日历读取权限后重试",
            )
        } catch (e: Exception) {
            throw CalendarFeedException(
                CalendarErr.sourceUnavailable,
                "系统日历查询失败：${e.message}",
            )
        }
    }

    /** YYYY-MM-DD → 本地时区当日 00:00 毫秒；非法返回 null（fail-closed，不兜底）。 */
    private fun parseLocalDayMillis(raw: String): Long? {
        if (!Regex("""^\d{4}-\d{2}-\d{2}$""").matches(raw)) return null
        return try {
            val cal = Calendar.getInstance(TimeZone.getDefault())
            cal.clear()
            cal.set(
                raw.substring(0, 4).toInt(),
                raw.substring(5, 7).toInt() - 1,
                raw.substring(8, 10).toInt(),
                0, 0, 0,
            )
            cal.timeInMillis
        } catch (e: NumberFormatException) {
            null
        }
    }

    /** 毫秒 → 本地时区 YYYY-MM-DD（全天事件浮当日界）。 */
    private fun localDate(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getDefault()
        }.format(Date(ms))

    /** 毫秒 → 带显式 offset 的 ISO 8601（内核不做二次解释）。 */
    private fun isoWithOffset(ms: Long): String {
        val base = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getDefault()
        }.format(Date(ms))
        val offsetMs = TimeZone.getDefault().getOffset(ms)
        if (offsetMs == 0) return "${base}Z"
        val sign = if (offsetMs >= 0) "+" else "-"
        val abs = kotlin.math.abs(offsetMs)
        val hh = (abs / 3_600_000).toString().padStart(2, '0')
        val mm = (abs % 3_600_000 / 60_000).toString().padStart(2, '0')
        return "$base$sign$hh:$mm"
    }

    private companion object {
        const val DAY_MS = 86_400_000L
    }
}
