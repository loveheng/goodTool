// 日历事件源端口与类型（移植自 lib/mcp/calendar_provider.dart 事件源子集）。
//
// 内核只依赖抽象接口，不碰 I/O；具体实现（ICS 拉取与 RFC 5545 解析、系统日历读取、
// 标记持久化）由上层注入（无头约束的 Kotlin 延续）。
//
// **JVM 同步化**：Dart 侧 query/feeds/readEvents 返回 Future（dart:async）；
// :core 为纯 JVM 同步内核，端口一律同步签名（真实 HTTP/异步适配随模块 #9，
// 调用方自行移出主线程）。
//
// URL 护栏（guardCalendarUrl / isForbiddenHost，SSRF 防护）随模块 #9 移植
// （其真实使用方 = 订阅源拉取与订阅管理命令）。
package com.goodhub.goodtools.core.calendar

// ---------------------------------------------------------------------------
// 共享常量（tools 层前置校验与源层复用，避免两侧魔法数漂移）
// ---------------------------------------------------------------------------

/** 订阅源刷新周期下限（分钟）。 */
const val CALENDAR_MIN_REFRESH_MIN: Int = 5

/** **C1**：查询跨度硬上限（天）。超限报 `ERR_RANGE_TOO_WIDE`，不静默截断。 */
const val CALENDAR_MAX_RANGE_DAYS: Int = 90

/** feed 列表持久化键（SettingsKv，JSON 数组）。 */
const val K_CALENDAR_FEEDS_KEY: String = "calendar_feeds"

/** ICS 原文缓存键前缀（`ics_body_<feedId>`）。G3：`unsubscribe` 必须清该前缀缓存。 */
const val K_ICS_BODY_PREFIX: String = "ics_body_"

/** 上次同步时间键前缀（`ics_sync_<feedId>`），`lastSyncTime` 与 G2 频控共用。 */
const val K_ICS_SYNC_PREFIX: String = "ics_sync_"

/** 订阅源刷新周期上限（分钟，1 周）。 */
const val CALENDAR_MAX_REFRESH_MIN: Int = 10080

/** 默认刷新周期（分钟，12 小时）。 */
const val CALENDAR_DEFAULT_REFRESH_MIN: Int = 720

/** 系统日历源在 feedId 命名空间中的保留 id（calendar_feeds 可见）。 */
const val K_SYSTEM_CALENDAR_FEED_ID: String = "system"

/** 结构化错误码（calendar.md D3 枚举；`sourceUnavailable` 为 fail-closed 口径）。 */
object CalendarErr {
    /** 查询跨度超过 90 天硬上限（C1：不静默截断）。 */
    const val rangeTooWide = "ERR_RANGE_TOO_WIDE"

    /** feedId 不存在（G1：Agent 无权凭空操作）。 */
    const val feedNotFound = "ERR_FEED_NOT_FOUND"

    /** URL 非法 / 明文 http / 回环与私网地址（SSRF 护栏）。 */
    const val invalidUrl = "ERR_INVALID_URL"

    /** ICS 解析失败。 */
    const val parseFailed = "ERR_PARSE_FAILED"

    /** 网络异常 / 超时。 */
    const val network = "ERR_NETWORK"

    /** 频控（G2：refresh 最小间隔）。 */
    const val rateLimited = "ERR_RATE_LIMITED"

    /** 端口实现缺位：源未注入时 **fail-closed**，不返回空列表假装「查到了但没有」。 */
    const val sourceUnavailable = "ERR_CALENDAR_SOURCE_UNAVAILABLE"

    /** 标记 id 不存在（日历 warnings 一律明确错误，Agent 无权凭空操作）。 */
    const val markerNotFound = "ERR_MARKER_NOT_FOUND"

    /** 系统日历未授权 READ_CALENDAR（fail-closed，不返回空列表假装无日程）。 */
    const val permissionDenied = "ERR_CALENDAR_PERMISSION"
}

/** 源层失败信号（携带机器码；上层捕获后转结构化错误，不把堆栈漏给 Agent）。 */
class CalendarFeedException(
    val code: String,
    message: String,
    val suggestion: String? = null,
) : Exception(message)

/** 日历事件（D2 轻量视图：剥离参会人 / 组织者 / 会议状态等会议专属字段）。 */
data class CalendarEvent(
    val uid: String,
    val title: String,
    /** ISO 8601 带显式 offset（B3）；全天事件按 B2 浮当地日界。 */
    val start: String,
    val end: String,
    val isAllDay: Boolean = false,
    val location: String? = null,
    val description: String? = null,
    /** `system` | `feed`。 */
    val source: String = "feed",
    val feedId: String? = null,
    val feedName: String? = null,
    val timezone: String? = null,
    val isCached: Boolean = false,
) {
    fun toJson(): Map<String, Any?> = buildMap {
        put("uid", uid)
        put("title", title)
        put("start", start)
        put("end", end)
        put("isAllDay", isAllDay)
        if (location != null) put("location", location)
        if (description != null) put("description", description)
        put("source", source)
        if (feedId != null) put("feedId", feedId)
        if (feedName != null) put("feedName", feedName)
        if (timezone != null) put("timezone", timezone)
        put("isCached", isCached)
    }
}

/** 订阅源（系统日历 / 在线 ICS）。 */
data class CalendarFeed(
    val id: String,
    val name: String,
    /** 已规整为 https 的地址（C3：`webcal://` → `https://`）。 */
    val url: String,
    val refreshMin: Int,
    val lastSyncTime: String? = null,
    val status: String = "ok",
) {
    fun toJson(): Map<String, Any?> = buildMap {
        put("id", id)
        put("name", name)
        put("url", url)
        put("refreshMin", refreshMin)
        if (lastSyncTime != null) put("lastSyncTime", lastSyncTime)
        put("status", status)
    }
}

/** 系统日历原始事件（平台通道回传的**未脱敏**原始视图；数据类住内核）。 */
data class SystemCalendarRawEvent(
    /** 事件行 id；同一事件跨天 RRULE 会出现多实例，uid 由合并层加日期后缀保证唯一。 */
    val uid: String,
    val calendarName: String,
    val title: String,
    val start: String,
    val end: String,
    val isAllDay: Boolean,
    val location: String? = null,
    val description: String? = null,
)

/** 查询结果：事件全量 + 子源 warnings（部分失败显式化，不静默降级）。 */
class CalendarQueryResult(
    /** 全量事件（`start → uid` 排序）。 */
    val events: List<CalendarEvent>,
    /** 子源失败清单（元素含 `source` / `code` / `message`）；非空时必须原样透出。 */
    val warnings: List<Map<String, Any?>> = emptyList(),
)

/** 事件源端口（ICS 拉取 + 解析 + 展开 + 脱敏；合并见 [CompositeCalendarProvider]）。 */
interface CalendarFeedProvider {
    /**
     * 按区间查询事件（C1 区间上限、C2 EXDATE/RECURRENCE-ID、D1 固定排序）。
     * 返回**全量**（按 `start → uid` 排序）；子源失败以 [CalendarQueryResult.warnings]
     * 显式透出，不静默丢路。
     */
    fun query(
        rangeStart: String,
        rangeEnd: String,
        timezone: String? = null,
        feedIds: List<String>? = null,
        includeSystem: Boolean = true,
    ): CalendarQueryResult

    /** 列出系统源与订阅源。 */
    fun feeds(): List<CalendarFeed>

    /** 强制同步；返回成功刷新的源数。[feedId] 为空表示全部。频控（G2）命中抛异常。 */
    fun refresh(feedId: String? = null): Int
}

/**
 * 缺省空实现：未注入真实 ICS 源时抛 [CalendarFeedException]
 * （code=ERR_CALENDAR_SOURCE_UNAVAILABLE）——**fail-closed 而非兜底**：
 * 不返回空列表假装「查到了但没有」。真实 HTTP 源（IcsFeedProvider）随模块 #9 注入。
 */
class NullCalendarFeedProvider : CalendarFeedProvider {
    override fun query(
        rangeStart: String,
        rangeEnd: String,
        timezone: String?,
        feedIds: List<String>?,
        includeSystem: Boolean,
    ): CalendarQueryResult = throw CalendarFeedException(
        CalendarErr.sourceUnavailable,
        "日历事件源（ICS / 系统日历）尚未接入",
    )

    override fun feeds(): List<CalendarFeed> =
        throw CalendarFeedException(CalendarErr.sourceUnavailable, "订阅源清单尚未接入")

    override fun refresh(feedId: String?): Int =
        throw CalendarFeedException(CalendarErr.sourceUnavailable, "订阅源同步尚未接入")
}

/** 系统日历读取端口（真实实现由平台层注入；无头测试用桩，须 fail-closed）。 */
interface SystemCalendarPort {
    /** 区间查询（`YYYY-MM-DD`，含首尾日）。 */
    fun readEvents(rangeStart: String, rangeEnd: String): List<SystemCalendarRawEvent>
}

// ---------------------------------------------------------------------------
// 设备时区端口（calendar.md 时区治理 B1 基准链）+ 订阅 URL 护栏（同源 calendar_provider.dart）
// ---------------------------------------------------------------------------

/**
 * 设备时区端口（B1 基准链）：`用户设置 calendar.timezone → 设备时区（本端口）→ UTC`。
 * 真实设备时区由装配件 / 平台层注入；无头测试与缺省装配走 [UtcTimezoneProvider]。
 */
interface DeviceTimezoneProvider {
    /** IANA 时区名（如 `Asia/Shanghai`）。 */
    val timezone: String
}

/**
 * B1 链终值：UTC。无头壳未接入平台时区通道前的缺省——**显式 UTC 而非假装本地**，
 * 出参 `timezone` 字段回写让 Agent 可知判断依据。
 */
class UtcTimezoneProvider : DeviceTimezoneProvider {
    override val timezone: String get() = "UTC"
}

/** 护栏结论：通过带规整后的 [uri]，拒绝带机器码与说明。 */
class UrlGuardResult private constructor(
    val uri: java.net.URI?,
    val code: String?,
    val message: String?,
) {
    val ok: Boolean
        get() = uri != null

    companion object {
        fun ok(uri: java.net.URI) = UrlGuardResult(uri, null, null)
        fun reject(code: String, message: String) = UrlGuardResult(null, code, message)
    }
}

/**
 * 规整并校验订阅 URL：
 * ① `webcal://` → `https://` 后**强制 HTTPS**，拒绝 `http` 明文回退（C3）；
 * ② 拒绝回环 / 私网 / 链路本地地址（防 SSRF 拉内网 ICS）。
 *
 * 纪律：URL 必须是**调用方显式传入的参数**，禁止 Agent 自造或「建议」订阅地址。
 * 内核不碰网络 API：地址判定走字符串与正则即可覆盖 RFC 1918 / 回环 / 链路本地。
 */
fun guardCalendarUrl(raw: Any?): UrlGuardResult {
    if (raw !is String || raw.isBlank()) {
        return UrlGuardResult.reject("MISSING_ARGUMENT", "缺少必填参数 url")
    }
    val uri = try {
        java.net.URI(raw.trim())
    } catch (e: Exception) {
        return UrlGuardResult.reject("ERR_INVALID_URL", "URL 无法解析：仅接受 https / webcal")
    }
    val scheme = uri.scheme?.lowercase() ?: ""
    val normalized: java.net.URI = when (scheme) {
        "webcal" ->
            // C3 协议规整：webcal 仅作「这是个日历」的语义标记，传输必须 HTTPS。
            try {
                java.net.URI(uri.toString().replaceFirst("^(?i)webcal:".toRegex(), "https:"))
            } catch (e: Exception) {
                return UrlGuardResult.reject("ERR_INVALID_URL", "URL 无法解析：仅接受 https / webcal")
            }
        "https" -> uri
        "http" ->
            return UrlGuardResult.reject(
                "ERR_INVALID_URL",
                "拒绝明文 http：webcal 已规整为 https，禁止降级回退",
            )
        else ->
            return UrlGuardResult.reject(
                "ERR_INVALID_URL",
                "不支持的协议：$scheme（仅接受 https / webcal）",
            )
    }
    if (normalized.host.isNullOrBlank()) {
        return UrlGuardResult.reject("ERR_INVALID_URL", "URL 缺少主机名")
    }
    if (isForbiddenHost(normalized.host!!)) {
        return UrlGuardResult.reject(
            "ERR_INVALID_URL",
            "拒绝回环 / 私网 / 链路本地地址（SSRF 护栏）：${normalized.host}",
        )
    }
    return UrlGuardResult.ok(normalized)
}

/** 回环与私网判定（IPv4 / IPv6 / 主机名）。 */
fun isForbiddenHost(host: String): Boolean {
    var h = host.lowercase().trim()
    // IPv6 字面量形如 [::1]
    if (h.startsWith("[") && h.endsWith("]")) h = h.substring(1, h.length - 1)

    if (h == "localhost" || h.endsWith(".localhost")) return true
    if (h == "::1" || h == "0.0.0.0" || h == "::") return true
    if (h.startsWith("::ffff:")) return true // IPv4-mapped，一律按私网处理

    val v4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$").find(h)
    if (v4 != null) {
        val o = listOf(
            v4.groupValues[1].toInt(),
            v4.groupValues[2].toInt(),
            v4.groupValues[3].toInt(),
            v4.groupValues[4].toInt(),
        )
        if (o.any { it > 255 }) return true // 非法 IPv4 字面量
        if (o[0] == 0 || o[0] == 10 || o[0] == 127) return true // 本网 / 私网 / 回环
        if (o[0] == 172 && o[1] >= 16 && o[1] <= 31) return true // 172.16.0.0/12
        if (o[0] == 192 && o[1] == 168) return true // 192.168.0.0/16
        if (o[0] == 169 && o[1] == 254) return true // 链路本地 169.254.0.0/16
        return false
    }

    if (h.contains(":")) {
        // IPv6：取首个 hextet 判 fe80::/10（链路本地）与 fc00::/7（唯一本地）。
        val head = h.split(":").first()
        val hextet = head.toIntOrNull(16) ?: return true
        if (hextet in 0xfe80..0xfebf) return true
        if (hextet in 0xfc00..0xfdff) return true
    }
    return false
}
