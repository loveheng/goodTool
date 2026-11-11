// P2-④ 步骤 A：RFC 5545 解析内核测试（C1 截断 / C2 EXDATE+override / D1 固定排序）。
// 移植自 test/ics_parser_test.dart。
package com.goodhub.goodtools.core.ics

import java.time.LocalDateTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class IcsParserTest {

    private fun parse(ics: String): IcsParseResult = IcsParser.parse(ics)

    private fun dt(y: Int, mo: Int, d: Int, h: Int = 0, mi: Int = 0): LocalDateTime =
        LocalDateTime.of(y, mo, d, h, mi)

    // ---------------- 基础解析 ----------------

    @Test
    fun `单次事件：UID・SUMMARY・起止・描述转义`() {
        val r = parse(
            """
BEGIN:VCALENDAR
VERSION:2.0
BEGIN:VEVENT
UID:e1@example.com
SUMMARY:项目复盘\, 全员
DESCRIPTION:第一行\n第二行
LOCATION:3F-会议室
DTSTART:20261020T020000Z
DTEND:20261020T030000Z
END:VEVENT
END:VCALENDAR
""",
        )
        assertEquals(1, r.events.size)
        assertTrue(r.warnings.isEmpty())
        val e = r.events.single()
        assertEquals("e1@example.com", e.uid)
        assertEquals("项目复盘, 全员", e.summary) // \, 反转义
        assertEquals("第一行\n第二行", e.description) // \n 反转义
        assertEquals(dt(2026, 10, 20, 2), e.start)
        assertEquals(dt(2026, 10, 20, 3), e.end)
        assertEquals(false, e.isAllDay)
    }

    @Test
    fun `续行展开（以空格开头）`() {
        val r = parse(
            """
BEGIN:VEVENT
UID:e2@x
SUMMARY:很长的标题被折
 成两行
DTSTART:20261020T020000Z
END:VEVENT
""",
        )
        assertEquals("很长的标题被折成两行", r.events.single().summary)
    }

    @Test
    fun `全天事件：VALUE=DATE + 缺省 DTEND = 次日 0 点`() {
        val r = parse(
            """
BEGIN:VEVENT
UID:e3@x
SUMMARY:国庆
DTSTART;VALUE=DATE:20261001
END:VEVENT
""",
        )
        val e = r.events.single()
        assertTrue(e.isAllDay)
        assertEquals(dt(2026, 10, 1), e.start)
        assertEquals(dt(2026, 10, 2), e.end) // 缺省规则：全天 = 1 天
    }

    @Test
    fun `VALARM・VTIMEZONE 内容被忽略`() {
        val r = parse(
            """
BEGIN:VCALENDAR
BEGIN:VTIMEZONE
TZID:Asia/Shanghai
BEGIN:STANDARD
DTSTART:19700101T000000
TZOFFSETFROM:+0800
TZOFFSETTO:+0800
END:STANDARD
END:VTIMEZONE
BEGIN:VEVENT
UID:e4@x
SUMMARY:带闹钟
DTSTART:20261020T020000Z
BEGIN:VALARM
TRIGGER:-PT15M
ACTION:DISPLAY
DESCRIPTION:提醒
END:VALARM
END:VEVENT
END:VCALENDAR
""",
        )
        assertEquals(1, r.events.size)
        assertEquals("带闹钟", r.events.single().summary)
    }

    @Test
    fun `缺 UID 或 DTSTART → 跳过并记 warning（不静默丢）`() {
        val r = parse(
            """
BEGIN:VEVENT
SUMMARY:没有 UID
DTSTART:20261020T020000Z
END:VEVENT
""",
        )
        assertTrue(r.events.isEmpty())
        assertTrue(r.warnings.isNotEmpty())
    }

    // ---------------- RRULE 展开（C1） ----------------

    @Test
    fun `DAILY + COUNT=3`() {
        val events = parse(
            """
BEGIN:VEVENT
UID:d1@x
SUMMARY:每日站会
DTSTART:20261019T013000Z
DTEND:20261019T014000Z
RRULE:FREQ=DAILY;COUNT=3
END:VEVENT
""",
        ).events
        val days = IcsExpander.expand(events, dt(2026, 10, 1), dt(2026, 11, 1))
            .map { it.start }
        assertEquals(
            listOf(
                dt(2026, 10, 19, 1, 30),
                dt(2026, 10, 20, 1, 30),
                dt(2026, 10, 21, 1, 30),
            ),
            days,
        )
    }

    @Test
    fun `WEEKLY + BYDAY=MO,WE,FR`() {
        val events = parse(
            """
BEGIN:VEVENT
UID:w1@x
SUMMARY:三次健身
DTSTART:20261019T013000Z
DTEND:20261019T023000Z
RRULE:FREQ=WEEKLY;BYDAY=MO,WE,FR;COUNT=6
END:VEVENT
""",
        ).events
        val starts = IcsExpander.expand(events, dt(2026, 10, 1), dt(2026, 11, 1))
            .map { it.start }
        assertTrue(starts.all { it.dayOfWeek.value in listOf(1, 3, 5) })
        assertEquals(6, starts.size)
    }

    @Test
    fun `MONTHLY + BYMONTHDAY=31 跨大小月 + 月末 clamp`() {
        val events = parse(
            """
BEGIN:VEVENT
UID:m1@x
SUMMARY:月末日
DTSTART:20261031T013000Z
DTEND:20261031T020000Z
RRULE:FREQ=MONTHLY;BYMONTHDAY=31;COUNT=4
END:VEVENT
""",
        ).events
        val starts = IcsExpander.expand(events, dt(2026, 10, 1), dt(2027, 3, 1))
            .map { it.start }
        // 11 月 / 2 月无 31 日 —— 按 RFC 这些月份**不触发**（不 clamp 伪造日期）
        assertEquals(
            listOf("2026-10-31", "2026-12-31", "2027-1-31"),
            starts.map { "${it.year}-${it.monthValue}-${it.dayOfMonth}" },
        )
    }

    @Test
    fun `UNTIL 限定`() {
        val events = parse(
            """
BEGIN:VEVENT
UID:u1@x
SUMMARY:直到某日
DTSTART:20261019T013000Z
DTEND:20261019T020000Z
RRULE:FREQ=DAILY;UNTIL=20261021T235959Z
END:VEVENT
""",
        ).events
        val starts = IcsExpander.expand(events, dt(2026, 10, 1), dt(2026, 12, 1))
            .map { it.start }
        assertEquals(3, starts.size) // 10-19、10-20、10-21
        assertEquals(21, starts.last().dayOfMonth)
    }

    @Test
    fun `C1：无限 DAILY 在宽区间被 maxInstances 截断`() {
        val events = parse(
            """
BEGIN:VEVENT
UID:c1@x
SUMMARY:无限
DTSTART:20260101T000000Z
DTEND:20260101T001000Z
RRULE:FREQ=DAILY
END:VEVENT
""",
        ).events
        val out = IcsExpander.expand(events, dt(2026, 1, 1), dt(2030, 1, 1))
        assertTrue(out.size <= ICS_MAX_INSTANCES)
    }

    @Test
    fun `区间外实例不返回（无 COUNT 无限规则天然安全）`() {
        val events = parse(
            """
BEGIN:VEVENT
UID:o1@x
SUMMARY:无限
DTSTART:20200101T000000Z
DTEND:20200101T001000Z
RRULE:FREQ=DAILY
END:VEVENT
""",
        ).events
        val out = IcsExpander.expand(events, dt(2026, 10, 1), dt(2026, 10, 8))
        assertEquals(7, out.size)
        assertEquals(dt(2026, 10, 1), out.first().start)
    }

    // ---------------- C2：EXDATE 与 override ----------------

    @Test
    fun `EXDATE 排除指定实例`() {
        val events = parse(
            """
BEGIN:VEVENT
UID:x1@x
SUMMARY:每日除周三
DTSTART:20261019T013000Z
DTEND:20261019T020000Z
RRULE:FREQ=DAILY;COUNT=3
EXDATE:20261020T013000Z
END:VEVENT
""",
        ).events
        val days = IcsExpander.expand(events, dt(2026, 10, 1), dt(2026, 11, 1))
            .map { it.start.dayOfMonth }
        assertEquals(listOf(19, 21), days) // 20 被排除
    }

    @Test
    fun `RECURRENCE-ID override 替换时间（不是追加）`() {
        val events = parse(
            """
BEGIN:VEVENT
UID:r1@x
SUMMARY:周会
DTSTART:20261019T013000Z
DTEND:20261019T020000Z
RRULE:FREQ=DAILY;COUNT=2
END:VEVENT
BEGIN:VEVENT
UID:r1@x
SUMMARY:周会（改到下午）
RECURRENCE-ID:20261020T013000Z
DTSTART:20261020T060000Z
DTEND:20261020T070000Z
END:VEVENT
""",
        ).events
        val starts = IcsExpander.expand(events, dt(2026, 10, 1), dt(2026, 11, 1))
            .map { it.start }
        assertEquals(
            listOf(dt(2026, 10, 19, 1, 30), dt(2026, 10, 20, 6)),
            starts,
        )
    }

    @Test
    fun `STATUS CANCELLED override 删除该实例`() {
        val events = parse(
            """
BEGIN:VEVENT
UID:r2@x
SUMMARY:周会
DTSTART:20261019T013000Z
DTEND:20261019T020000Z
RRULE:FREQ=DAILY;COUNT=2
END:VEVENT
BEGIN:VEVENT
UID:r2@x
SUMMARY:周会
RECURRENCE-ID:20261020T013000Z
DTSTART:20261020T013000Z
DTEND:20261020T020000Z
STATUS:CANCELLED
END:VEVENT
""",
        ).events
        val days = IcsExpander.expand(events, dt(2026, 10, 1), dt(2026, 11, 1))
            .map { it.start.dayOfMonth }
        assertEquals(listOf(19), days)
    }

    // ---------------- D1 固定排序 ----------------

    @Test
    fun `同输入可重放：start asc → uid asc`() {
        val events = parse(
            """
BEGIN:VEVENT
UID:b@x
SUMMARY:后
DTSTART:20261020T010000Z
DTEND:20261020T011000Z
END:VEVENT
BEGIN:VEVENT
UID:a@x
SUMMARY:先
DTSTART:20261020T010000Z
DTEND:20261020T011000Z
END:VEVENT
""",
        ).events
        val uids = IcsExpander.expand(events, dt(2026, 10, 1), dt(2026, 11, 1))
            .map { it.event.uid }
        assertEquals(listOf("a@x", "b@x"), uids) // 同时刻按 uid
    }

    // ---------------- 不支持的 FREQ ----------------

    @Test
    fun `HOURLY 跳过并记 warning`() {
        val r = parse(
            """
BEGIN:VEVENT
UID:h1@x
SUMMARY:每小时
DTSTART:20261020T000000Z
DTEND:20261020T001000Z
RRULE:FREQ=HOURLY;COUNT=5
END:VEVENT
""",
        )
        assertNull(r.events.single().rrule) // 降为单次
        assertTrue(r.warnings.single().contains("FREQ"))
    }
}
