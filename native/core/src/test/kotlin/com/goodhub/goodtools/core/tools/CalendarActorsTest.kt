// P2-⑤ W 档 Actor + 前置校验测试（移植自 test/calendar_actors_test.dart）：
// 网关装配 CommandGateway（登记 Actor）后，走通
// 「admits → validate(SSRF/必填/枚举) → Actor 派发 → 信封派生 isError」全链路。
package com.goodhub.goodtools.core.tools

import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.calendar.K_CALENDAR_FEEDS_KEY
import com.goodhub.goodtools.core.mcp.CategoryTool
import com.goodhub.goodtools.core.mcp.InMemoryKv
import com.goodhub.goodtools.core.mcp.SubActionResult
import com.goodhub.goodtools.core.mcp.parseToPlain
import com.goodhub.goodtools.core.service.InMemoryMarkerStore
import com.goodhub.goodtools.core.service.decodeMarker
import com.goodhub.goodtools.core.service.encodeMarker
import com.goodhub.goodtools.core.service.registerCalendarActors
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CalendarActorsTest {

    @Suppress("UNCHECKED_CAST")
    private fun envelope(result: SubActionResult): Map<String, Any?> =
        parseToPlain(result.content.first()["text"] as String) as Map<String, Any?>

    @Suppress("UNCHECKED_CAST")
    private fun errorOf(result: SubActionResult): Map<String, Any?> =
        envelope(result)["error"] as Map<String, Any?>

    @Suppress("UNCHECKED_CAST")
    private fun kvFeeds(kv: InMemoryKv): List<Map<String, Any?>> {
        val raw = kv.settingsGet(K_CALENDAR_FEEDS_KEY)!!
        return parseToPlain(raw) as List<Map<String, Any?>>
    }

    // ---------------- G6 前置校验（在派发前拦截，buildCommand 无法表达失败） ----------------

    @Test
    fun `subscribe 缺 url 私网地址 http 明文 refreshMin 越界`() {
        val gateway = CommandGateway()
        val kv = InMemoryKv()
        val markers = InMemoryMarkerStore()
        registerCalendarActors(gateway, kv = kv, markers = markers)
        val tool = buildSystemPimTool(gateway, markers = markers)

        val cases = listOf(
            linkedMapOf<String, Any?>() to "MISSING_ARGUMENT",
            linkedMapOf<String, Any?>("url" to "https://127.0.0.1/a.ics") to "ERR_INVALID_URL",
            linkedMapOf<String, Any?>("url" to "http://example.com/a.ics") to "ERR_INVALID_URL",
            linkedMapOf<String, Any?>("url" to "https://example.com/a.ics", "refreshMin" to 1) to "INVALID_ARGUMENT",
            linkedMapOf<String, Any?>("url" to "https://example.com/a.ics", "refreshMin" to 99999) to "INVALID_ARGUMENT",
        )
        for ((payload, expected) in cases) {
            val r = tool.call("calendar_subscribe", payload)
            assertTrue(r.isError, "$payload")
            assertTrue(errorOf(r)["code"].toString().contains(expected), "$payload")
        }
    }

    @Test
    fun `webcal 被规整为 https 后放行`() {
        val gateway = CommandGateway()
        val kv = InMemoryKv()
        val markers = InMemoryMarkerStore()
        registerCalendarActors(gateway, kv = kv, markers = markers)
        val tool = buildSystemPimTool(gateway, markers = markers)

        val r = tool.call("calendar_subscribe", linkedMapOf("url" to "webcal://example.com/holiday.ics"))
        assertFalse(r.isError)
        assertEquals("https://example.com/holiday.ics", envelope(r)["url"])
    }

    @Test
    fun `marker_add 非法 category 无年份且无 baseYear 非法 leapPolicy`() {
        val gateway = CommandGateway()
        val kv = InMemoryKv()
        val markers = InMemoryMarkerStore()
        registerCalendarActors(gateway, kv = kv, markers = markers)
        val tool = buildSystemPimTool(gateway, markers = markers)

        assertTrue(
            errorOf(
                tool.call(
                    "calendar_marker_add",
                    linkedMapOf("originalDate" to "2018-10-19", "title" to "x", "category" to "party"),
                ),
            )["code"].toString().contains("INVALID_ARGUMENT"),
        )
        assertTrue(
            errorOf(
                tool.call(
                    "calendar_marker_add",
                    linkedMapOf("originalDate" to "10-19", "title" to "x", "category" to "birthday"),
                ),
            )["code"].toString().contains("MISSING_ARGUMENT"),
        )
        assertTrue(
            errorOf(
                tool.call(
                    "calendar_marker_add",
                    linkedMapOf(
                        "originalDate" to "2018-10-19", "title" to "x",
                        "category" to "birthday", "leapPolicy" to "whatever",
                    ),
                ),
            )["code"].toString().contains("INVALID_ARGUMENT"),
        )
    }

    // ---------------- Actor 派发与信封（G6：success=false ⇒ isError=true） ----------------

    @Test
    fun `marker_add 成功并落库（baseYear 自动派生）`() {
        val gateway = CommandGateway()
        val kv = InMemoryKv()
        val markers = InMemoryMarkerStore()
        registerCalendarActors(gateway, kv = kv, markers = markers)
        val tool = buildSystemPimTool(gateway, markers = markers)

        val r = tool.call(
            "calendar_marker_add",
            linkedMapOf("originalDate" to "2018-10-19", "title" to "妈妈的生日", "category" to "birthday"),
        )
        assertFalse(r.isError)
        val markerId = envelope(r)["markerId"] as String
        val stored = markers.list(rangeStart = "2018-01-01", rangeEnd = "2026-12-31")
        assertEquals(markerId, stored.single().id)
        assertEquals(2018, stored.single().baseYear) // 从完整日期派生
        assertEquals("birthday", stored.single().category)
        assertEquals(true, stored.single().isAnnual)
        assertEquals("ignoreLeap", stored.single().leapPolicy)
    }

    @Test
    fun `marker_add 无年份格式加显式 baseYear`() {
        val gateway = CommandGateway()
        val kv = InMemoryKv()
        val markers = InMemoryMarkerStore()
        registerCalendarActors(gateway, kv = kv, markers = markers)
        val tool = buildSystemPimTool(gateway, markers = markers)

        val r = tool.call(
            "calendar_marker_add",
            linkedMapOf(
                "originalDate" to "10-19", "title" to "纪念日",
                "category" to "anniversary", "baseYear" to 2018,
            ),
        )
        assertFalse(r.isError)
        val stored = markers.list(rangeStart = "2000-01-01", rangeEnd = "2099-12-31")
        assertEquals(2018, stored.single().baseYear)
    }

    @Test
    fun `marker_delete 成功与不存在 ERR_MARKER_NOT_FOUND`() {
        val gateway = CommandGateway()
        val kv = InMemoryKv()
        val markers = InMemoryMarkerStore()
        registerCalendarActors(gateway, kv = kv, markers = markers)
        val tool = buildSystemPimTool(gateway, markers = markers)

        val add = envelope(
            tool.call(
                "calendar_marker_add",
                linkedMapOf("originalDate" to "2018-10-19", "title" to "t", "category" to "birthday"),
            ),
        )
        val id = add["markerId"] as String
        val ok = tool.call("calendar_marker_delete", linkedMapOf("markerId" to id))
        assertFalse(ok.isError)
        val again = tool.call("calendar_marker_delete", linkedMapOf("markerId" to id))
        assertTrue(again.isError)
        assertTrue(errorOf(again)["code"].toString().contains("ERR_MARKER_NOT_FOUND"))
    }

    @Test
    fun `subscribe 幂等：同 url 不建重复源，返回已有 feedId`() {
        val gateway = CommandGateway()
        val kv = InMemoryKv()
        val markers = InMemoryMarkerStore()
        registerCalendarActors(gateway, kv = kv, markers = markers)
        val tool = buildSystemPimTool(gateway, markers = markers)

        val first = envelope(tool.call("calendar_subscribe", linkedMapOf("url" to "https://example.com/a.ics", "name" to "节假日")))
        val second = envelope(tool.call("calendar_subscribe", linkedMapOf("url" to "https://example.com/a.ics")))
        assertEquals(first["feedId"], second["feedId"])
        assertEquals(true, second["idempotent"])
        assertEquals(1, kvFeeds(kv).size)
    }

    @Test
    fun `unsubscribe 成功与不存在 ERR_FEED_NOT_FOUND`() {
        val gateway = CommandGateway()
        val kv = InMemoryKv()
        val markers = InMemoryMarkerStore()
        registerCalendarActors(gateway, kv = kv, markers = markers)
        val tool = buildSystemPimTool(gateway, markers = markers)

        val add = envelope(tool.call("calendar_subscribe", linkedMapOf("url" to "https://example.com/a.ics")))
        val id = add["feedId"] as String
        val ok = tool.call("calendar_unsubscribe", linkedMapOf("feedId" to id))
        assertFalse(ok.isError)
        val again = tool.call("calendar_unsubscribe", linkedMapOf("feedId" to id))
        assertTrue(again.isError)
        assertTrue(errorOf(again)["code"].toString().contains("ERR_FEED_NOT_FOUND"))
    }

    @Test
    fun `refresh fail-closed：ICS 未实现不假装同步成功`() {
        val gateway = CommandGateway()
        val kv = InMemoryKv()
        val markers = InMemoryMarkerStore()
        registerCalendarActors(gateway, kv = kv, markers = markers)
        val tool = buildSystemPimTool(gateway, markers = markers)

        val r = tool.call("calendar_refresh", linkedMapOf())
        assertTrue(r.isError)
        assertTrue(errorOf(r)["code"].toString().contains("ERR_CALENDAR_SOURCE_UNAVAILABLE"))
    }

    // ---------------- 门禁与 Actor 未登记时的行为 ----------------

    @Test
    fun `未登记 Actor 的网关 PERMISSION_DENIED 且 validate 不执行`() {
        val bare = buildSystemPimTool(CommandGateway())
        // 若 validate 先于 admits 执行，缺 url 会返回 MISSING_ARGUMENT；
        // 顺序必须是 admits → validate，故此处应为 PERMISSION_DENIED。
        val r = bare.call("calendar_subscribe", linkedMapOf())
        assertTrue(r.isError)
        assertTrue(r.content.first()["text"].toString().contains("PERMISSION_DENIED"))
    }

    @Test
    fun `R 档不受门禁影响`() {
        val gateway = CommandGateway()
        val kv = InMemoryKv()
        val markers = InMemoryMarkerStore()
        registerCalendarActors(gateway, kv = kv, markers = markers)
        val tool = buildSystemPimTool(gateway, markers = markers)

        val r = tool.call(
            "calendar_workdays_between",
            linkedMapOf("startDate" to "2026-10-01", "endDate" to "2026-10-11"),
        )
        assertFalse(r.isError)
    }

    // ---------------- 标记 store 编解码往返 ----------------

    @Test
    fun `encode 与 decode 保真（含默认值）`() {
        val markers = InMemoryMarkerStore()
        val id = markers.addMarker(
            originalDate = "2018-10-19",
            title = "t",
            category = "milestone",
            isAnnual = false,
            isLunar = true,
            leapPolicy = "strictLeap",
        )
        val all = markers.list(rangeStart = "2018-01-01", rangeEnd = "2018-12-31")
        val m = all.single()
        assertEquals(id, m.id)
        assertEquals(false, m.isAnnual)
        assertEquals(true, m.isLunar)
        assertEquals("strictLeap", m.leapPolicy)
        val round = decodeMarker(encodeMarker(m))
        assertEquals(m.id, round.id)
        assertEquals(m.leapPolicy, round.leapPolicy)
    }
}
