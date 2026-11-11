// ICS 源真实链路测试（移植自 test/ics_feed_provider_test.dart，provider 直测层）：
// 本地 HttpServer + kv 订阅源 → query / refresh / 频控 / 陈旧回退 / 脱敏。
// e2e（subscribe Actor → query）已由 CalendarActorsTest 覆盖，此处不重复。
package com.goodhub.goodtools.core.calendar

import com.goodhub.goodtools.core.mcp.InMemoryKv
import com.goodhub.goodtools.core.mcp.SettingsKeys
import com.goodhub.goodtools.core.mcp.encode
import com.goodhub.goodtools.core.mcp.parseToPlain
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.util.concurrent.Executors

class IcsFeedProviderTest {

    private lateinit var server: HttpServer
    private var serverUp = true
    private val kv = InMemoryKv()

    private fun startStub() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newSingleThreadExecutor()
        server.createContext("/") { exchange ->
            synchronized(this) {
                if (serverUp) {
                    val bytes = SAMPLE_ICS.toByteArray(Charsets.UTF_8)
                    exchange.sendResponseHeaders(200, bytes.size.toLong())
                    exchange.responseBody.use { it.write(bytes) }
                } else {
                    exchange.sendResponseHeaders(500, -1)
                }
            }
            exchange.close()
        }
        server.start()
    }

    private fun provider(): IcsFeedProvider = IcsFeedProvider(
        kv,
        host = server.address.hostName,
        port = server.address.port,
        scheme = "http",
    )

    private fun subscribe(id: String = "feed_1") {
        kv.settingsSet(
            mapOf(
                K_CALENDAR_FEEDS_KEY to encode(
                    listOf(mapOf("id" to id, "name" to "节假日", "url" to "https://example.com/holiday.ics")),
                ),
            ),
        )
    }

    @Test
    fun `订阅后 query 返回 ICS 事件含 RRULE 展开与全天事件`() {
        startStub()
        subscribe()
        val j = provider().query("2026-10-01", "2026-10-31")
        assertEquals(4, j.events.size) // 全天 1 + RRULE 3 个每日站会

        val allday = j.events.first { it.isAllDay }
        assertEquals("2026-10-01", allday.start) // 全天输出纯日期
        assertEquals("团建", allday.title)
        assertEquals("feed_1:trip@x", allday.uid) // G4 复合键
        assertEquals("feed", allday.source)

        val standups = j.events.filter { it.title == "每日站会" }
        assertEquals(3, standups.size)
        assertEquals("2026-10-05T01:30:00Z", standups.first().start)
        // D1 固定排序
        val starts = j.events.map { it.start }
        assertEquals(starts.sorted(), starts)
    }

    @Test
    fun `第二次 query 命中缓存并标 isCached 不再打网络`() {
        startStub()
        subscribe()
        val p = provider()
        p.query("2026-10-01", "2026-10-31")
        // 关闭 server：若还打网络，第二次查询必失败
        serverUp = false
        val j = p.query("2026-10-01", "2026-10-31")
        assertEquals(4, j.events.size)
        assertEquals(true, j.events.first().isCached)
    }

    @Test
    fun `无缓存且拉取失败结构化错误 ERR_NETWORK`() {
        startStub()
        serverUp = false
        subscribe()
        try {
            provider().query("2026-10-01", "2026-10-31")
            throw AssertionError("未抛出异常")
        } catch (e: CalendarFeedException) {
            assertEquals(CalendarErr.network, e.code)
        }
    }

    @Test
    fun `脱敏默认开手机号邮箱被替换`() {
        startStub()
        subscribe()
        val j = provider().query("2026-10-01", "2026-10-31")
        val e = j.events.first { it.title == "团建" }
        assertTrue(e.location!!.contains("[已隐藏]"))
        assertTrue(!e.location!!.contains("1381234"))
        assertTrue(e.description!!.contains("[已隐藏]"))
    }

    @Test
    fun `脱敏开关关原文透出`() {
        startStub()
        kv.settingsSet(mapOf(SettingsKeys.privacyMaskPii to "0"))
        subscribe()
        val j = provider().query("2026-10-01", "2026-10-31")
        val e = j.events.first { it.title == "团建" }
        assertTrue(e.location!!.contains("13812345678"))
    }

    @Test
    fun `C1 跨度超 90 天 ERR_RANGE_TOO_WIDE`() {
        startStub()
        subscribe()
        try {
            provider().query("2026-01-01", "2026-12-31")
            throw AssertionError("未抛出异常")
        } catch (e: CalendarFeedException) {
            assertEquals(CalendarErr.rangeTooWide, e.code)
        }
    }

    @Test
    fun `非法区间 MISSING_ARGUMENT`() {
        startStub()
        subscribe()
        try {
            provider().query("bad", "2026-10-31")
            throw AssertionError("未抛出异常")
        } catch (e: CalendarFeedException) {
            assertEquals("MISSING_ARGUMENT", e.code)
        }
    }

    @Test
    fun `refresh 成功刷新并写 lastSyncTime`() {
        startStub()
        subscribe()
        val p = provider()
        assertEquals(1, p.refresh(null))
        val list = p.feeds()
        assertEquals(1, list.size)
        assertNotNull(list.single().lastSyncTime)
        assertEquals("ok", list.single().status)
    }

    @Test
    fun `G2 30 秒内重复 refresh ERR_RATE_LIMITED`() {
        startStub()
        subscribe()
        val p = provider()
        p.refresh(null)
        try {
            p.refresh(null)
            throw AssertionError("未抛出异常")
        } catch (e: CalendarFeedException) {
            assertEquals(CalendarErr.rateLimited, e.code)
        }
    }

    @Test
    fun `G2 指定不存在的 feedId ERR_FEED_NOT_FOUND`() {
        startStub()
        subscribe()
        try {
            provider().refresh("feed_nope")
            throw AssertionError("未抛出异常")
        } catch (e: CalendarFeedException) {
            assertEquals(CalendarErr.feedNotFound, e.code)
        }
    }

    @Test
    fun `G3 退订清缓存由 Actor 负责本层键位约定稳定`() {
        startStub()
        subscribe()
        val p = provider()
        p.refresh(null)
        // refresh 后 body/sync 键落 KV（unsubscribe 清理由 CalendarActors 承担，见其测试）。
        assertTrue(kv.settingsGet("${K_ICS_BODY_PREFIX}feed_1") != null)
        assertTrue(kv.settingsGet("${K_ICS_SYNC_PREFIX}feed_1") != null)
        // feeds 空配置 → 空列表
        kv.settingsSet(mapOf(K_CALENDAR_FEEDS_KEY to "[]"))
        assertEquals(0, p.feeds().size)
    }
}

private const val SAMPLE_ICS = """
BEGIN:VCALENDAR
VERSION:2.0
BEGIN:VEVENT
UID:trip@x
SUMMARY:团建
DTSTART;VALUE=DATE:20261001
DTEND;VALUE=DATE:20261002
LOCATION:北京市朝阳区某路 13812345678 号
DESCRIPTION:值班表见邮件，联系 ops@example.com
END:VEVENT
BEGIN:VEVENT
UID:standup@x
SUMMARY:每日站会
DTSTART:20261005T013000Z
DTEND:20261005T014000Z
RRULE:FREQ=DAILY;COUNT=3
END:VEVENT
END:VCALENDAR
"""
