// ICS 订阅源真实实现（移植自 lib/service/ics_feed_provider.dart）：
// `CalendarFeedProvider` 端口的实现。逐条落实 calendar.md：
//   - C3 传输层：gzip 强制解压、重定向上限 [ICS_MAX_REDIRECTS] 跳、请求超时 10s、
//     失败**回退上次缓存**并标 `isCached`
//   - C1 区间上限 90 天（防御性复检；工具层已拦）
//   - G1 幂等 / G3 缓存生命周期：`unsubscribe` 清缓存由 Actor 负责；本层负责读写
//   - G2 频控：refresh 最小间隔 30s（KV 记时间戳）+ 单 feed 串行
//   - D1 固定排序 `start → uid`；G4 事件主键 `feedId:uid` 复合键（跨源防碰撞）
//   - E 拍板脱敏：`maskPii` 默认开 PII_MASK_PHONE_EMAIL
//
// **JVM 同步化**（模块 #6 裁决）；gzip 解压经 SimpleHttp（HttpURLConnection 手动解压）。
package com.goodhub.goodtools.core.calendar

import com.goodhub.goodtools.core.ics.IcsExpander
import com.goodhub.goodtools.core.ics.IcsParser
import com.goodhub.goodtools.core.ics.maskPii
import com.goodhub.goodtools.core.ics.piiMaskEnabledBy
import com.goodhub.goodtools.core.http.SimpleHttp
import com.goodhub.goodtools.core.mcp.SettingsKeys
import com.goodhub.goodtools.core.mcp.SettingsKv
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** 重定向上限（C3）。 */
const val ICS_MAX_REDIRECTS = 3

/** 拉取超时（毫秒；C3：超时回退上次缓存并标 `isCached`）。 */
const val ICS_REQUEST_TIMEOUT_MS = 10_000L

/** refresh 最小间隔（G2 频控，秒）。 */
const val ICS_REFRESH_MIN_INTERVAL_SEC = 30

class IcsFeedProvider(
    private val kv: SettingsKv,
    /** 测试注入口：把生产地址改写到本地 server（null = 原样请求）。 */
    private val host: String? = null,
    private val port: Int? = null,
    private val scheme: String = "https",
) : CalendarFeedProvider {

    override fun feeds(): List<CalendarFeed> {
        val raw = kv.settingsGet(K_CALENDAR_FEEDS_KEY) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        val decoded = try {
            com.goodhub.goodtools.core.mcp.parseToPlain(raw)
        } catch (e: Exception) {
            return emptyList()
        }
        if (decoded !is List<*>) return emptyList()
        val entries = decoded.filterIsInstance<Map<*, *>>()
        // 同步时间逐源读（对齐 Dart 逐键 await）。
        val syncTimes = entries.associate { m ->
            val id = (m["id"] as? String) ?: ""
            id to syncTime(id)
        }
        return entries.map { m ->
            val id = (m["id"] as? String) ?: ""
            CalendarFeed(
                id = id,
                name = (m["name"] as? String) ?: "",
                url = (m["url"] as? String) ?: "",
                refreshMin = (m["refreshMin"] as? Number)?.toInt() ?: CALENDAR_DEFAULT_REFRESH_MIN,
                lastSyncTime = (m["lastSyncTime"] as? String)
                    ?: syncTimes[id]?.toString(),
                status = (m["status"] as? String) ?: "ok",
            )
        }
    }

    override fun query(
        rangeStart: String,
        rangeEnd: String,
        timezone: String?,
        feedIds: List<String>?,
        includeSystem: Boolean,
    ): CalendarQueryResult {
        val from = parseDay(rangeStart)
            ?: throw CalendarFeedException("MISSING_ARGUMENT", "rangeStart / rangeEnd 须为合法 YYYY-MM-DD")
        val to = parseDay(rangeEnd)
            ?: throw CalendarFeedException("MISSING_ARGUMENT", "rangeStart / rangeEnd 须为合法 YYYY-MM-DD")
        // C1 防御性复检（工具层已拦；源层是最后一道闸）。
        if (Duration.between(from, to).toDays() > CALENDAR_MAX_RANGE_DAYS) {
            throw CalendarFeedException(
                CalendarErr.rangeTooWide,
                "查询跨度超过上限 $CALENDAR_MAX_RANGE_DAYS 天（YYYY-MM-DD）",
                "缩小区间后重试",
            )
        }

        val all = feeds()
        val selected = if (feedIds.isNullOrEmpty()) {
            all
        } else {
            all.filter { f -> feedIds.contains(f.id) }
        }

        // U12a：脱敏开关态每次查询现读（`'0'` = 用户显式关闭；未设置 = 开，
        // 保护性缺省对齐 E 拍板）。用户改开关即时生效，无需重建源。
        val mask = piiMaskEnabledBy(kv.settingsGet(SettingsKeys.privacyMaskPii))

        val out = mutableListOf<CalendarEvent>()
        for (feed in selected) {
            val body = bodyOf(feed.id, feed.url, allowStale = true) ?: continue
            val parsed = IcsParser.parse(body.text)
            for (i in IcsExpander.expand(
                parsed.events,
                from,
                // 区间含末日：ICS 展开按 [from, to+1d) 过滤，避免全天事件丢最后一天。
                to.plusDays(1),
            )) {
                out.add(toEvent(feed, i, cached = body.cached, mask = mask))
            }
        }

        // D1 固定排序 start → uid（复合键已含 feedId，跨源稳定）。
        out.sortWith(compareBy({ it.start }, { it.uid }))
        return CalendarQueryResult(out)
    }

    override fun refresh(feedId: String?): Int {
        val all = feeds()
        if (!feedId.isNullOrEmpty()) {
            if (all.none { f -> f.id == feedId }) {
                throw CalendarFeedException(
                    CalendarErr.feedNotFound, "feedId 不存在：$feedId",
                    "先用 calendar_feeds 列出可用源",
                )
            }
        }
        val targets = if (feedId.isNullOrEmpty()) all else all.filter { f -> f.id == feedId }

        // G2 频控：无缓存 + 距上次刷新 < 最小间隔 → 拒绝（防 Agent 循环调用打爆网络）。
        val now = Instant.now()
        for (f in targets) {
            val last = syncTime(f.id)
            if (last != null && Duration.between(last, now).seconds < ICS_REFRESH_MIN_INTERVAL_SEC) {
                throw CalendarFeedException(
                    CalendarErr.rateLimited,
                    "刷新过于频繁：距上次同步不足 $ICS_REFRESH_MIN_INTERVAL_SEC 秒",
                    "订阅源按 refreshMin 周期自动刷新，无需手动触发",
                )
            }
        }

        var ok = 0
        for (f in targets) {
            // 串行刷新（单源并发锁的最简形式：调用方线程内不并发）。
            val body = fetch(f.url)
            kv.settingsSet(mapOf("$K_ICS_BODY_PREFIX${f.id}" to body))
            kv.settingsSet(mapOf("$K_ICS_SYNC_PREFIX${f.id}" to now.toString()))
            ok++
        }
        return ok
    }

    // -----------------------------------------------------------------
    // 缓存与传输
    // -----------------------------------------------------------------

    private data class BodyOf(val text: String, val cached: Boolean)

    /** 取 ICS 原文：缓存优先（allowStale）；无缓存则网络拉取，失败回退缓存或抛错。
     *
     *  [cached]=true 表示命中缓存（含拉取失败时的陈旧回退），由调用方写进
     *  CalendarEvent.isCached，**不把陈旧数据混充实时**。 */
    private fun bodyOf(feedId: String, url: String, allowStale: Boolean): BodyOf? {
        val cached = kv.settingsGet("$K_ICS_BODY_PREFIX$feedId")
        if (!cached.isNullOrEmpty() && allowStale) {
            return BodyOf(cached, cached = true)
        }
        return try {
            val body = fetch(url)
            kv.settingsSet(mapOf("$K_ICS_BODY_PREFIX$feedId" to body))
            BodyOf(body, cached = false)
        } catch (e: CalendarFeedException) {
            if (!cached.isNullOrEmpty()) return BodyOf(cached, cached = true)
            throw e
        }
    }

    private fun fetch(url: String): String {
        var current = rewriteUrl(url)
        var hops = 0
        while (true) {
            val resp = try {
                SimpleHttp.get(current, ICS_REQUEST_TIMEOUT_MS)
            } catch (e: com.goodhub.goodtools.core.http.HttpTimeoutException) {
                throw CalendarFeedException(
                    CalendarErr.network, "ICS 拉取超时（10s）",
                    "已自动回退上次缓存（如有）",
                )
            } catch (e: Exception) {
                throw CalendarFeedException(
                    CalendarErr.network, "网络不可达：${e.message ?: e.javaClass.simpleName}",
                    "检查网络连接后重试",
                )
            }
            if (resp.status in intArrayOf(301, 302, 303, 307)) {
                val loc = resp.location
                if (loc == null || hops >= ICS_MAX_REDIRECTS) {
                    throw CalendarFeedException(
                        CalendarErr.network, "重定向缺失或超过 $ICS_MAX_REDIRECTS 跳上限",
                        "检查订阅地址稳定性，或换一个直链",
                    )
                }
                current = resolveRedirect(current, loc)
                hops++
                continue
            }
            if (resp.status != 200) {
                throw CalendarFeedException(
                    CalendarErr.network, "ICS 拉取失败：HTTP ${resp.status}",
                    "检查地址可达性；超时会自动回退上次缓存",
                )
            }
            return resp.text
        }
    }

    /** 重定向解析：相对地址按当前 URL 解析（对齐 Dart `Uri.resolve`）。 */
    private fun resolveRedirect(base: String, loc: String): String {
        val baseUri = URI(base)
        val resolved = baseUri.resolve(loc)
        return rewriteUrl(resolved.toString())
    }

    /** 测试注入口：把生产地址改写到本地 server。 */
    private fun rewriteUrl(url: String): String {
        val parsed = URI(url)
        if (host == null) return url
        val q = parsed.rawQuery
        val portPart = port?.toString() ?: parsed.port.takeIf { it != -1 }?.toString()
        return buildString {
            append(scheme).append("://").append(host)
            if (portPart != null) append(":").append(portPart)
            append(parsed.rawPath ?: "/")
            if (!q.isNullOrEmpty()) append("?").append(q)
        }
    }

    private fun syncTime(feedId: String): Instant? {
        val raw = kv.settingsGet("$K_ICS_SYNC_PREFIX$feedId")
        if (raw.isNullOrEmpty()) return null
        return try {
            Instant.parse(raw)
        } catch (e: Exception) {
            try {
                OffsetDateTime.parse(raw).toInstant()
            } catch (e2: Exception) {
                null
            }
        }
    }

    // -----------------------------------------------------------------
    // 转换：实例 → CalendarEvent（脱敏 + 复合键）
    // -----------------------------------------------------------------

    private fun toEvent(
        feed: CalendarFeed,
        inst: com.goodhub.goodtools.core.ics.IcsInstance,
        cached: Boolean,
        mask: Boolean,
    ): CalendarEvent {
        val e = inst.event
        return CalendarEvent(
            // G4：跨源 UID 可能碰撞，事件主键用 feedId:uid 复合键。
            uid = "${feed.id}:${e.uid}",
            title = e.summary ?: "(无标题)",
            start = iso(inst.start, e.isAllDay),
            end = iso(inst.end, e.isAllDay),
            isAllDay = e.isAllDay,
            // U12a：开关关 = 原文透出（用户显式选择）；开/未设置 = maskPii 默认档。
            location = if (mask) maskPii(e.location) else e.location,
            description = if (mask) maskPii(e.description) else e.description,
            source = "feed",
            feedId = feed.id,
            feedName = feed.name,
            timezone = null,
            isCached = cached,
        )
    }

    private fun iso(dt: LocalDateTime, isAllDay: Boolean): String {
        // TZID / 浮动 ICS 时间按「名义 UTC」不解释 IANA 规则（P2-② 口径）。
        val d = dt.atOffset(ZoneOffset.UTC)
        if (isAllDay) {
            return d.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
        }
        return d.format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'"))
    }

    private fun parseDay(raw: String): LocalDateTime? {
        val m = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").find(raw.trim()) ?: return null
        val (y, mo, d) = m.destructured
        val dt = try {
            LocalDateTime.of(y.toInt(), mo.toInt(), d.toInt(), 0, 0)
        } catch (e: Exception) {
            return null
        }
        if (dt.year != y.toInt()) return null
        return dt
    }
}

// URLEncoder 引用防误删（buildUri 场景由 http 层承担；此处保留 UTF-8 编码语义提示）。
@Suppress("unused")
private val _enc = StandardCharsets.UTF_8
