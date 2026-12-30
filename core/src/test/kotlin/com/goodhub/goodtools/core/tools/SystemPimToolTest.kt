// P1e system_pim 适配层测试（移植自 test/system_pim_tool_test.dart）：
// 15 action 与能力文档 1:1 对账、**W 档写门禁真验**
// （未授权 → PERMISSION_DENIED 且执行体未触达；登记后 → 走 CommandGateway 派发）、
// 时间推演纯函数确定性、C1 区间红线、源缺位 fail-closed、订阅 URL 的 SSRF 护栏。
package com.goodhub.goodtools.core.tools

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.calendar.CalendarErr
import com.goodhub.goodtools.core.calendar.CalendarEvent
import com.goodhub.goodtools.core.calendar.CalendarFeed
import com.goodhub.goodtools.core.calendar.CalendarFeedProvider
import com.goodhub.goodtools.core.calendar.CalendarQueryResult
import com.goodhub.goodtools.core.calendar.EmptyHolidayProvider
import com.goodhub.goodtools.core.calendar.HolidayEntry
import com.goodhub.goodtools.core.calendar.HolidayProvider
import com.goodhub.goodtools.core.calendar.guardCalendarUrl
import com.goodhub.goodtools.core.mcp.CategoryTool
import com.goodhub.goodtools.core.mcp.SubActionResult
import com.goodhub.goodtools.core.mcp.parseToPlain
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@Suppress("UNCHECKED_CAST")
private fun jsonOf(r: SubActionResult): Map<String, Any?> =
    parseToPlain(r.content.first()["text"] as String) as Map<String, Any?>

@Suppress("UNCHECKED_CAST")
private fun errOf(r: SubActionResult): Map<String, Any?> = jsonOf(r)["error"] as Map<String, Any?>

/** 非结构化错误（网关层拒绝）走 `[前缀:code] message` 文本，非 JSON。 */
private fun textOf(r: SubActionResult): String = r.content.first()["text"] as String

private fun tool(
    feeds: CalendarFeedProvider? = null,
    holidays: HolidayProvider? = null,
): CategoryTool = buildSystemPimTool(
    CommandGateway(),
    feeds = feeds,
    holidays = holidays ?: EmptyHolidayProvider(),
)

/** 可覆写的节假日表（验证 F3 注入与确定性）。 */
private class FakeHolidays : HolidayProvider {
    val entries = listOf(
        HolidayEntry("2026-10-01", "国庆节", "holiday"),
        HolidayEntry("2026-10-10", "国庆调休补班", "workday"),
    )

    /** 2026-10-01(四)~10-11(日)：10-01 假、10-03/04 周末、10-10 补班计入、10-11 周末。 */
    val expectedWorkdays = 7

    override val version: String get() = "fake-1"

    override fun between(startDate: String, endDate: String): List<HolidayEntry> =
        entries.filter { it.date >= startDate && it.date <= endDate }
}

/** 事件源桩（验证注入后 R 档走通）。 */
private class FakeFeeds : CalendarFeedProvider {
    override fun query(
        rangeStart: String,
        rangeEnd: String,
        timezone: String?,
        feedIds: List<String>?,
        includeSystem: Boolean,
    ): CalendarQueryResult = CalendarQueryResult(
        listOf(
            CalendarEvent(
                uid = "uid-1",
                title = "国庆节",
                start = "2026-10-01T00:00:00+08:00",
                end = "2026-10-02T00:00:00+08:00",
                isAllDay = true,
                source = "feed",
                feedId = "f1",
                feedName = "节假日",
            ),
        ),
    )

    override fun feeds(): List<CalendarFeed> = listOf(
        CalendarFeed(id = "f1", name = "节假日", url = "https://example.com/h.ics", refreshMin = 720),
    )

    override fun refresh(feedId: String?): Int = 0
}

/** 固定节假日表（按日期键注入，time_now 工作日/节假日分支的确定性数据源）。 */
private class FixedHolidays(entries: Map<String, Pair<String, String>>) : HolidayProvider {
    private val entries = entries

    override val version: String get() = "test-1"

    override fun between(startDate: String, endDate: String): List<HolidayEntry> =
        entries.entries
            .filter { it.key >= startDate && it.key <= endDate }
            .map { HolidayEntry(it.key, it.value.first, it.value.second) }
}

class SystemPimToolTest {

    // ---------------- 能力矩阵 1:1 对账（G1，防改名 / 自造） ----------------

    @Test
    fun `恰好 15 个 action，名称与 product calendar md 第一列一致`() {
        @Suppress("UNCHECKED_CAST")
        val props = (tool().toSchema()["inputSchema"] as Map<String, Any?>)["properties"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val enums = ((props["action"] as Map<String, Any?>)["enum"] as List<String>).sorted()
        assertEquals(
            listOf(
                "calendar_date_calc",
                "calendar_date_diff",
                "calendar_feeds",
                "calendar_marker_add",
                "calendar_marker_delete",
                "calendar_marker_list",
                "calendar_month_grid",
                "calendar_query",
                "calendar_refresh",
                "calendar_resolve_date",
                "calendar_subscribe",
                "calendar_tz_convert",
                "calendar_unsubscribe",
                "calendar_workdays_between",
                "time_now",
            ),
            enums,
        )
    }

    @Test
    fun `每个 action 描述带紧凑参数签名（消参数盲盒）`() {
        val desc = tool().toSchema()["description"] as String
        for (sig in listOf("calendar_query(", "calendar_subscribe(", "calendar_marker_add(", "calendar_date_calc(")) {
            assertTrue(desc.contains(sig))
        }
    }

    // ---------------- W 档写门禁（G3 / arch-guard R7 首次真验） ----------------

    @Test
    fun `未登记 Actor PERMISSION_DENIED 执行体未被触达`() {
        val t = tool()
        for (action in listOf(
            "calendar_subscribe",
            "calendar_unsubscribe",
            "calendar_refresh",
            "calendar_marker_add",
            "calendar_marker_delete",
        )) {
            // 执行体被触达会抛 UnsupportedOperationException，故「正常返回 +
            // PERMISSION_DENIED」即证明网关层在执行体之前拦下了（物理级）。
            val r = t.call(action, linkedMapOf("url" to "https://example.com/a.ics"))
            assertTrue(r.isError, action)
            // 网关层拒绝是非结构化文本错误，前缀由派发层注入（G1）
            assertTrue(
                textOf(r).startsWith("[system_pim.$action: PERMISSION_DENIED]"),
                action,
            )
        }
    }

    @Test
    fun `登记 Actor 后 经 CommandGateway 派发 命令名等于 action 名`() {
        val gw = CommandGateway()
        val seen = mutableListOf<Command>()
        gw.register("calendar_subscribe") { cmd ->
            seen.add(cmd)
            listOf(linkedMapOf("type" to "text", "text" to "subscribed"))
        }
        val t = buildSystemPimTool(gw)
        val r = t.call(
            "calendar_subscribe",
            linkedMapOf("url" to "https://example.com/holiday.ics", "name" to "节假日"),
        )
        assertFalse(r.isError)
        assertEquals("calendar_subscribe", seen.single().name)
        assertEquals("https://example.com/holiday.ics", seen.single().payload["url"])
        // Actor 返回的 content 被网关层包成 success 结果原样透出
        assertEquals("subscribed", r.content.first()["text"])
    }

    @Test
    fun `越权键命中 同样被拦（forbiddenKeys）`() {
        val gw = CommandGateway()
        gw.forbiddenKeys = setOf("name")
        gw.register("calendar_subscribe") { _ ->
            listOf(linkedMapOf("type" to "text", "text" to "should not happen"))
        }
        val t = buildSystemPimTool(gw)
        val r = t.call(
            "calendar_subscribe",
            linkedMapOf("url" to "https://example.com/a.ics", "name" to "越权"),
        )
        assertTrue(r.isError)
        assertTrue(textOf(r).contains("PERMISSION_DENIED"))
    }

    @Test
    fun `R 档不受写门禁影响（无需登记即可执行）`() {
        val r = tool().call(
            "calendar_date_diff",
            linkedMapOf("startDate" to "2026-01-01", "endDate" to "2026-01-10"),
        )
        assertFalse(r.isError)
    }

    // ---------------- 时间推演纯函数（F1 确定性） ----------------

    @Test
    fun `date_diff 总天数加成分跨度（大小月 闰年严格）`() {
        val j = jsonOf(
            tool().call(
                "calendar_date_diff",
                linkedMapOf("startDate" to "2026-01-31", "endDate" to "2026-03-01"),
            ),
        )
        assertEquals(29L, j["totalDays"])
        // 成分跨度：1/31 → 3/1 = 1 个月零 1 天（不是「29 天 ≈ 1 个月」的近似）
        assertEquals(
            linkedMapOf("years" to 0L, "months" to 1L, "days" to 1L, "hours" to 0L),
            j["span"],
        )
    }

    @Test
    fun `date_diff 闰年 2024-02-28 到 2024-03-01 等于 2 天`() {
        val j = jsonOf(
            tool().call(
                "calendar_date_diff",
                linkedMapOf("startDate" to "2024-02-28", "endDate" to "2024-03-01"),
            ),
        )
        assertEquals(2L, j["totalDays"])
    }

    @Test
    fun `date_calc days 增量`() {
        val j = jsonOf(
            tool().call(
                "calendar_date_calc",
                linkedMapOf("baseDate" to "2026-10-20", "delta" to linkedMapOf("days" to 3)),
            ),
        )
        assertEquals("2026-10-23", j["targetDate"])
        assertEquals(true, j["isWorkday"]) // 2026-10-23 周五
    }

    @Test
    fun `date_calc months 月末 clamp（1 月 31 加 1 月等于 2 月 28 不滚到 3 月 3）`() {
        val j = jsonOf(
            tool().call(
                "calendar_date_calc",
                linkedMapOf("baseDate" to "2026-01-31", "delta" to linkedMapOf("months" to 1)),
            ),
        )
        assertEquals("2026-02-28", j["targetDate"])
    }

    @Test
    fun `date_calc workdays 跳过周末`() {
        val j = jsonOf(
            tool().call(
                "calendar_date_calc",
                linkedMapOf("baseDate" to "2026-10-16", "delta" to linkedMapOf("workdays" to 1)),
            ),
        )
        assertEquals("2026-10-19", j["targetDate"]) // 跳过周六日到周一
    }

    @Test
    fun `workdays_between 节假日与调休补班明细（HolidayProvider 可覆写）`() {
        val fake = FakeHolidays()
        val j = jsonOf(
            buildSystemPimTool(CommandGateway(), holidays = fake).call(
                "calendar_workdays_between",
                linkedMapOf("startDate" to "2026-10-01", "endDate" to "2026-10-11"),
            ),
        )
        assertEquals(10L, j["totalDays"])
        assertEquals(
            listOf(linkedMapOf("date" to "2026-10-01", "name" to "国庆节")),
            j["holidays"],
        )
        assertEquals(
            listOf(
                linkedMapOf(
                    "date" to "2026-10-10",
                    "name" to "国庆调休补班",
                    "type" to "workday",
                ),
            ),
            j["adjustments"],
        )
        // 调休补班优先级最高：10-10 是周六但仍计入工作日
        assertEquals(7L, j["workdays"])
        assertEquals("fake-1", j["holidayTableVersion"])
    }

    @Test
    fun `date_diff excludeWeekends 与 excludeHolidays 独立生效`() {
        val t = buildSystemPimTool(CommandGateway(), holidays = FakeHolidays())
        val base = linkedMapOf<String, Any?>("startDate" to "2026-10-01", "endDate" to "2026-10-11")
        val both = jsonOf(t.call("calendar_date_diff", base + linkedMapOf("excludeWeekends" to true, "excludeHolidays" to true)))
        val none = jsonOf(t.call("calendar_date_diff", base))
        assertTrue((both["workdays"] as Number).toDouble() < (none["workdays"] as Number).toDouble())
        assertEquals("fake-1", both["holidayTableVersion"])
    }

    // ---------------- 入参校验（不静默兜底） ----------------

    @Test
    fun `日期溢出（2026-02-31）MISSING_ARGUMENT 不滚到下月`() {
        val r = tool().call(
            "calendar_date_diff",
            linkedMapOf("startDate" to "2026-02-31", "endDate" to "2026-03-01"),
        )
        assertTrue(r.isError)
        assertTrue(errOf(r)["code"].toString().contains("MISSING_ARGUMENT"))
    }

    @Test
    fun `delta 非整数 INVALID_ARGUMENT`() {
        val r = tool().call(
            "calendar_date_calc",
            linkedMapOf("baseDate" to "2026-10-20", "delta" to linkedMapOf("days" to "三天")),
        )
        assertTrue(errOf(r)["code"].toString().contains("INVALID_ARGUMENT"))
    }

    @Test
    fun `delta 空对象 MISSING_ARGUMENT`() {
        val r = tool().call(
            "calendar_date_calc",
            linkedMapOf("baseDate" to "2026-10-20", "delta" to linkedMapOf<String, Any?>()),
        )
        assertTrue(errOf(r)["code"].toString().contains("MISSING_ARGUMENT"))
    }

    @Test
    fun `C1 查询跨度超 90 天 ERR_RANGE_TOO_WIDE（不静默截断）`() {
        val r = tool().call(
            "calendar_query",
            linkedMapOf("rangeStart" to "2026-01-01", "rangeEnd" to "2026-06-30"),
        )
        assertTrue(errOf(r)["code"].toString().contains("ERR_RANGE_TOO_WIDE"))
        assertTrue(errOf(r)["suggestion"].toString().contains("缩小区间"))
    }

    @Test
    fun `枚举外 action UNKNOWN_ACTION（不幻觉执行）`() {
        val r = tool().call("calendar_create_meeting", linkedMapOf())
        assertTrue(r.content.first()["text"].toString().contains("UNKNOWN_ACTION"))
    }

    // ---------------- 源缺位 fail-closed（不返回空列表假装查到） ----------------

    @Test
    fun `calendar_query 未注入源 ERR_CALENDAR_SOURCE_UNAVAILABLE`() {
        val r = tool().call("calendar_query", linkedMapOf("rangeStart" to "2026-10-01", "rangeEnd" to "2026-10-07"))
        assertTrue(r.isError)
        assertTrue(errOf(r)["code"].toString().contains("ERR_CALENDAR_SOURCE_UNAVAILABLE"))
    }

    @Test
    fun `calendar_feeds 未注入源 ERR_CALENDAR_SOURCE_UNAVAILABLE`() {
        val r = tool().call("calendar_feeds", linkedMapOf())
        assertTrue(r.isError)
        assertTrue(errOf(r)["code"].toString().contains("ERR_CALENDAR_SOURCE_UNAVAILABLE"))
    }

    @Test
    fun `calendar_month_grid 未注入源 ERR_CALENDAR_SOURCE_UNAVAILABLE`() {
        val r = tool().call("calendar_month_grid", linkedMapOf("year" to 2026, "month" to 10))
        assertTrue(r.isError)
        assertTrue(errOf(r)["code"].toString().contains("ERR_CALENDAR_SOURCE_UNAVAILABLE"))
    }

    @Test
    fun `calendar_marker_list 未注入源 ERR_CALENDAR_SOURCE_UNAVAILABLE`() {
        val r = tool().call(
            "calendar_marker_list",
            linkedMapOf("rangeStart" to "2026-10-01", "rangeEnd" to "2026-10-07"),
        )
        assertTrue(r.isError)
        assertTrue(errOf(r)["code"].toString().contains("ERR_CALENDAR_SOURCE_UNAVAILABLE"))
    }

    @Test
    fun `注入 feed 源后 query 与 feeds 走通`() {
        val t = buildSystemPimTool(CommandGateway(), feeds = FakeFeeds())
        val q = t.call("calendar_query", linkedMapOf("rangeStart" to "2026-10-01", "rangeEnd" to "2026-10-07"))
        assertFalse(q.isError)
        assertTrue((jsonOf(q)["events"] as List<*>).isNotEmpty())
        val f = t.call("calendar_feeds", linkedMapOf())
        assertEquals(1, (jsonOf(f)["feeds"] as List<*>).size)
    }

    // ---------------- 订阅 URL 护栏（SSRF / 强制 HTTPS，安全关键） ----------------

    @Test
    fun `https 正常通过 webcal 规整为 https`() {
        assertTrue(guardCalendarUrl("https://example.com/a.ics").ok)
        val w = guardCalendarUrl("webcal://example.com/a.ics")
        assertTrue(w.ok)
        assertEquals("https", w.uri!!.scheme)
    }

    @Test
    fun `http 明文 拒绝（禁止降级回退）`() {
        val r = guardCalendarUrl("http://example.com/a.ics")
        assertFalse(r.ok)
        assertEquals("ERR_INVALID_URL", r.code)
    }

    private val forbiddenHosts = listOf(
        "127.0.0.1", "10.1.2.3", "192.168.1.1", "172.16.0.1", "172.31.255.255",
        "169.254.169.254", "0.0.0.0", "localhost", "cal.localhost",
        "::1", "fe80::1", "fc00::1", "fd12:3456::1", "[::ffff:127.0.0.1]",
    )

    @Test
    fun `拒绝回环 私网 链路本地 全对账`() {
        for (host in forbiddenHosts) {
            val r = guardCalendarUrl("https://$host/a.ics")
            assertFalse(r.ok, host)
            assertEquals("ERR_INVALID_URL", r.code, host)
        }
    }

    @Test
    fun `公网地址 172 32 0 1（不在私网段）放行`() {
        assertTrue(guardCalendarUrl("https://172.32.0.1/a.ics").ok)
    }

    @Test
    fun `空值与无主机 MISSING_ARGUMENT 或 ERR_INVALID_URL`() {
        assertEquals("MISSING_ARGUMENT", guardCalendarUrl(null).code)
        assertEquals("ERR_INVALID_URL", guardCalendarUrl("not a url").code)
        assertEquals("ERR_INVALID_URL", guardCalendarUrl("ftp://example.com/a").code)
    }

    // ---------------- time_now（当前时刻锚点） ----------------

    private fun utcToday(): String =
        ZonedDateTime.now(ZoneId.of("UTC")).toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE)

    @Test
    fun `缺省 UTC now 带显式 offset 加 epochMs 加 weekday 加空表不编造节假日`() {
        val j = jsonOf(tool().call("time_now", linkedMapOf()))
        assertEquals(true, j["success"])
        assertEquals("UTC", j["timezone"])
        assertNotNull(j["now"])
        assertEquals("+00:00", j["offset"])
        assertTrue(j["epochMs"] is Long)
        assertTrue(Regex("^周[一二三四五六日]$").containsMatchIn(j["weekday"].toString()))
        assertEquals(utcToday(), j["date"])
        // 空表口径：isWorkday 仅按周末判定，无 holidayName 键（不编造放假）。
        val now = ZonedDateTime.now(ZoneId.of("UTC"))
        val expectedWorkday =
            now.dayOfWeek.value != 6 && now.dayOfWeek.value != 7
        assertEquals(expectedWorkday, j["isWorkday"])
        assertFalse(j.containsKey("holidayName"))
        assertEquals("empty-0", j["holidayTableVersion"])
    }

    @Test
    fun `时区入参 Asia Shanghai 投影（offset 与 date 随时区）`() {
        val j = jsonOf(tool().call("time_now", linkedMapOf("timezone" to "Asia/Shanghai")))
        assertEquals("Asia/Shanghai", j["timezone"])
        assertEquals("+08:00", j["offset"])
        assertNotNull(j["now"])
    }

    @Test
    fun `holiday 表命中当日 isWorkday=false 加 holidayName 回写`() {
        val today = utcToday()
        val j = jsonOf(
            tool(holidays = FixedHolidays(mapOf(today to ("国庆节" to "holiday")))).call("time_now", linkedMapOf()),
        )
        assertEquals(today, j["date"])
        assertEquals(false, j["isWorkday"])
        assertEquals("国庆节", j["holidayName"])
    }

    @Test
    fun `调休补班日 isWorkday=true 加 holidayName 带补班标注`() {
        val today = utcToday()
        val j = jsonOf(
            tool(holidays = FixedHolidays(mapOf(today to ("国庆节" to "workday")))).call("time_now", linkedMapOf()),
        )
        assertEquals(true, j["isWorkday"])
        assertEquals("国庆节（调休补班）", j["holidayName"])
    }

    @Test
    fun `非法时区 INVALID_ARGUMENT（不兜底 UTC）`() {
        val e = errOf(tool().call("time_now", linkedMapOf("timezone" to "Mars/Olympus")))
        assertTrue(e["code"].toString().contains("INVALID_ARGUMENT"))
    }
}
