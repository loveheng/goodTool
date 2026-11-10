// 日历 W 档命令执行体（P2-⑤，移植自 lib/service/calendar_actors.dart）：
// service 层，由**装配件**登记进 CommandGateway。
//
// 纪律（G3 / arch-guard R7 / standards §2.3）：本文件是唯一持有写端口
// （CalendarMarkerWriter / feed 列表）的一侧；鉴权由 CategoryTool 网关层在
// 派发前执行，本文件不再做鉴权，只做**业务规则 + 存储**。
//
// 输出约定（「Actor 信封」）：首条 text 统一为 JSON 信封
// `{'success': bool, ...}`；`success: false` 时附 `error: {code, message, suggestion?}`
// （D3 结构化错误，禁散文）。CategoryTool 据此信封的 `success` 派生 MCP `isError`
// （见 CategoryToolFace 的 fromActor），保证「业务失败 = isError:true」。
package com.goodhub.goodtools.core.service

import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.action.UserCommandResult
import com.goodhub.goodtools.core.calendar.CalendarErr
import com.goodhub.goodtools.core.calendar.CalendarFeed
import com.goodhub.goodtools.core.calendar.CalendarFeedProvider
import com.goodhub.goodtools.core.calendar.CalendarFeedException
import com.goodhub.goodtools.core.calendar.CalendarMarkerWriter
import com.goodhub.goodtools.core.calendar.CALENDAR_DEFAULT_REFRESH_MIN
import com.goodhub.goodtools.core.calendar.CALENDAR_MAX_REFRESH_MIN
import com.goodhub.goodtools.core.calendar.CALENDAR_MIN_REFRESH_MIN
import com.goodhub.goodtools.core.calendar.K_CALENDAR_FEEDS_KEY
import com.goodhub.goodtools.core.calendar.K_ICS_BODY_PREFIX
import com.goodhub.goodtools.core.calendar.K_ICS_SYNC_PREFIX
import com.goodhub.goodtools.core.calendar.guardCalendarUrl
import com.goodhub.goodtools.core.mcp.SettingsKv
import com.goodhub.goodtools.core.mcp.encode
import com.goodhub.goodtools.core.mcp.parseToPlain
import java.security.SecureRandom

private val feedIdRandom = SecureRandom()

private fun newFeedId(): String {
    val n = feedIdRandom.nextLong() and 0xFFFFFFFFL
    return "feed_${n.toString(16).padStart(8, '0')}"
}

/** 在 [gateway] 登记日历 5 个 W 档命令（命令名 = action 名）。
 *
 * [markers] 为标记写端口，[kv] 供 feed 列表与频控时间戳读写，
 * [feeds] 为事件源（`refresh` 的真实同步入口；缺省 null ⇒ fail-closed）。
 */
fun registerCalendarActors(
    gateway: CommandGateway,
    kv: SettingsKv,
    markers: CalendarMarkerWriter,
    feeds: CalendarFeedProvider? = null,
) {
    gateway.register("calendar_subscribe") { cmd -> subscribe(kv, cmd.payload) }
    gateway.register("calendar_unsubscribe") { cmd -> unsubscribe(kv, cmd.payload) }
    gateway.register("calendar_refresh") { cmd -> refresh(feeds, cmd.payload) }
    gateway.register("calendar_marker_add") { cmd -> markerAdd(markers, cmd.payload) }
    gateway.register("calendar_marker_delete") { cmd -> markerDelete(markers, cmd.payload) }
}

/** 用户侧（App 设置页）日历写命令：复用同一份 W 档逻辑，但回**类型化**
 *  [UserCommandResult]——UI 不 jsonDecode（R2），且 AI 不可经工具面触达（信任模型）。
 *
 *  与 [registerCalendarActors]（AI 侧，文本信封）**物理分离**：同一写逻辑、不同出口，
 *  落在同一个 CommandGateway 实例的两个注册表。
 */
fun registerCalendarUserActors(
    gateway: CommandGateway,
    kv: SettingsKv,
    feeds: CalendarFeedProvider? = null,
) {
    gateway.registerUser("calendar_subscribe") { cmd -> userResult(subscribe(kv, cmd.payload)) }
    gateway.registerUser("calendar_unsubscribe") { cmd -> userResult(unsubscribe(kv, cmd.payload)) }
    gateway.registerUser("calendar_refresh") { cmd -> userResult(refresh(feeds, cmd.payload)) }
}

/** 把 W 档文本信封（`{success, ...}`）转类型化用户结果（转换在适配层做，UI 不触 JSON）。 */
private fun userResult(envelope: List<Map<String, Any?>>): UserCommandResult {
    val text = envelope
        .firstOrNull { it["type"] == "text" }
        ?.get("text") as? String
    if (text.isNullOrEmpty()) {
        return UserCommandResult.failure("PARSE_FAILED", "命令未返回文本信封")
    }
    @Suppress("UNCHECKED_CAST")
    val decoded = parseToPlain(text) as Map<String, Any?>
    if (decoded["success"] == true) {
        return UserCommandResult.success(decoded)
    }
    @Suppress("UNCHECKED_CAST")
    val err = decoded["error"] as? Map<String, Any?>
    return UserCommandResult.failure(
        (err?.get("code") as? String) ?: "UNKNOWN",
        (err?.get("message") as? String) ?: "未知错误",
        suggestion = err?.get("suggestion") as? String,
    )
}

// ---------------------------------------------------------------------------
// 订阅源
// ---------------------------------------------------------------------------

private fun subscribe(kv: SettingsKv, payload: Map<String, Any?>): List<Map<String, Any?>> {
    // 防御性复检：装配路径若绕过子操作 validate，此处仍须拦（SSRF 是安全关键，
    // 宁可双查也不漏）。
    val guard = guardCalendarUrl(payload["url"])
    if (!guard.ok) {
        return fail(guard.code!!, guard.message!!)
    }
    val uri = guard.uri!!

    val refresh = payload["refreshMin"]
    if (refresh != null) {
        val n = (refresh as? Int) ?: refresh.toString().toIntOrNull()
        if (n == null || n < CALENDAR_MIN_REFRESH_MIN || n > CALENDAR_MAX_REFRESH_MIN) {
            return fail(
                "INVALID_ARGUMENT",
                "refreshMin 须为 $CALENDAR_MIN_REFRESH_MIN~$CALENDAR_MAX_REFRESH_MIN 分钟：$refresh",
                suggestion = "默认 $CALENDAR_DEFAULT_REFRESH_MIN（12 小时）；填 0 表示仅手动刷新",
            )
        }
    }

    val feeds = loadFeeds(kv)
    val url = uri.toString()
    // G1 幂等：同 url 不建重复源，返回已有 feedId。
    for (f in feeds) {
        if (f.url == url) {
            return ok(
                linkedMapOf(
                    "feedId" to f.id,
                    "idempotent" to true,
                    "url" to f.url,
                    "name" to f.name,
                    "refreshMin" to f.refreshMin,
                ),
            )
        }
    }

    val rawName = payload["name"]
    val name = (rawName as? String)?.trim()?.ifEmpty { null } ?: uri.host
    val refreshMin = (refresh as? Int)
        ?: (if (refresh == null) CALENDAR_DEFAULT_REFRESH_MIN else refresh.toString().toInt())
    val feed = CalendarFeed(
        id = newFeedId(),
        name = name,
        url = url,
        refreshMin = refreshMin,
    )
    saveFeeds(kv, feeds + feed)
    return ok(
        linkedMapOf(
            "feedId" to feed.id,
            "url" to feed.url,
            "name" to feed.name,
            "refreshMin" to feed.refreshMin,
        ),
    )
}

private fun unsubscribe(kv: SettingsKv, payload: Map<String, Any?>): List<Map<String, Any?>> {
    val feedId = payload["feedId"]
    if (feedId !is String || feedId.isBlank()) {
        return fail("MISSING_ARGUMENT", "缺少必填参数 feedId")
    }
    val feeds = loadFeeds(kv).toMutableList()
    val before = feeds.size
    feeds.removeAll { it.id == feedId }
    if (feeds.size == before) {
        // G1：对不存在的 feedId 明确错误（Agent 无权凭空操作）
        return fail(CalendarErr.feedNotFound, "feedId 不存在：$feedId", suggestion = "先用 calendar_feeds 列出可用源")
    }
    saveFeeds(kv, feeds)
    // G3 缓存生命周期：退订必须清该 feedId 的 ICS 缓存与同步时间。
    kv.settingsSet(
        mapOf(
            "$K_ICS_BODY_PREFIX$feedId" to "",
            "$K_ICS_SYNC_PREFIX$feedId" to "",
        ),
    )
    return ok(linkedMapOf("feedId" to feedId))
}

private fun refresh(
    feeds: CalendarFeedProvider?,
    payload: Map<String, Any?>,
): List<Map<String, Any?>> {
    val provider = feeds
        // fail-closed：没有真实源时不假装同步成功（success:true 会让 Agent 以为数据已更新）。
        ?: return fail(
            CalendarErr.sourceUnavailable,
            "订阅源同步（ICS 拉取与解析）尚未接入",
            suggestion = "装配 IcsFeedProvider 后本命令生效；查询请用 calendar_query",
        )
    return try {
        val feedId = payload["feedId"] as? String
        val updated = provider.refresh(feedId)
        ok(linkedMapOf("updatedCount" to updated))
    } catch (e: CalendarFeedException) {
        fail(e.code, e.message ?: "", suggestion = e.suggestion)
    }
}

// ---------------------------------------------------------------------------
// 重要事件标记
// ---------------------------------------------------------------------------

private fun markerAdd(
    markers: CalendarMarkerWriter,
    payload: Map<String, Any?>,
): List<Map<String, Any?>> {
    val originalDate = payload["originalDate"]
    val title = payload["title"]
    val category = payload["category"]
    if (originalDate !is String || originalDate.isBlank()) {
        return fail("MISSING_ARGUMENT", "缺少必填参数 originalDate")
    }
    if (title !is String || title.isBlank()) {
        return fail("MISSING_ARGUMENT", "缺少必填参数 title")
    }
    if (category !is String || category !in setOf("birthday", "anniversary", "milestone")) {
        return fail("INVALID_ARGUMENT", "category 须为 birthday | anniversary | milestone：$category")
    }
    val leapPolicy = payload["leapPolicy"] ?: "ignoreLeap"
    if (leapPolicy !is String || leapPolicy !in setOf("ignoreLeap", "strictLeap", "followRegular")) {
        return fail("INVALID_ARGUMENT", "leapPolicy 须为 ignoreLeap | strictLeap | followRegular：$leapPolicy")
    }

    val baseYear: Int? = when (val by = payload["baseYear"]) {
        null -> null
        is Int -> by
        is Long -> by.toInt()
        else -> by.toString().toIntOrNull()
    }
    if (payload["baseYear"] != null && baseYear == null) {
        return fail("INVALID_ARGUMENT", "baseYear 不是合法整数")
    }
    // originalDate 无年份（MM-DD）时必须显式 baseYear（「年份单一真相源」）。
    val fullDate = Regex("^\\d{4}-\\d{2}-\\d{2}$").containsMatchIn(originalDate.trim())
    if (!fullDate && baseYear == null) {
        return fail("MISSING_ARGUMENT", "originalDate 为无年份格式（$originalDate），必须显式传 baseYear")
    }

    fun asBool(v: Any?): Boolean =
        v == true || v.toString().lowercase() == "true"

    val id = markers.addMarker(
        originalDate = originalDate,
        title = title.trim(),
        category = category,
        baseYear = baseYear,
        isAnnual = if (payload["isAnnual"] == null) true else asBool(payload["isAnnual"]),
        isLunar = asBool(payload["isLunar"]),
        leapPolicy = leapPolicy,
    )
    return ok(
        linkedMapOf(
            "markerId" to id,
            "title" to title.trim(),
            "category" to category,
        ),
    )
}

private fun markerDelete(
    markers: CalendarMarkerWriter,
    payload: Map<String, Any?>,
): List<Map<String, Any?>> {
    val markerId = payload["markerId"]
    if (markerId !is String || markerId.isBlank()) {
        return fail("MISSING_ARGUMENT", "缺少必填参数 markerId")
    }
    val deleted = markers.deleteMarker(markerId)
    if (!deleted) {
        return fail("ERR_MARKER_NOT_FOUND", "markerId 不存在：$markerId", suggestion = "先用 calendar_marker_list 查询区间内标记")
    }
    return ok(linkedMapOf("markerId" to markerId))
}

// ---------------------------------------------------------------------------
// feed 列表持久化（SettingsKv，JSON 数组）
// ---------------------------------------------------------------------------

private fun loadFeeds(kv: SettingsKv): List<CalendarFeed> {
    val raw = kv.settingsGet(K_CALENDAR_FEEDS_KEY) ?: return emptyList()
    if (raw.isBlank()) return emptyList()
    val decoded = try {
        parseToPlain(raw)
    } catch (e: Exception) {
        return emptyList() // 损坏数据按空处理（下一次写入即覆盖修复）
    }
    if (decoded !is List<*>) return emptyList()
    return decoded.mapNotNull { e ->
        @Suppress("UNCHECKED_CAST")
        val m = e as? Map<String, Any?> ?: return@mapNotNull null
        CalendarFeed(
            id = (m["id"] as? String) ?: "",
            name = (m["name"] as? String) ?: "",
            url = (m["url"] as? String) ?: "",
            refreshMin = (m["refreshMin"] as? Number)?.toInt() ?: CALENDAR_DEFAULT_REFRESH_MIN,
            lastSyncTime = m["lastSyncTime"] as? String,
            status = (m["status"] as? String) ?: "ok",
        )
    }
}

private fun saveFeeds(kv: SettingsKv, feeds: List<CalendarFeed>) {
    kv.settingsSet(mapOf(K_CALENDAR_FEEDS_KEY to encode(feeds.map { it.toJson() })))
}

// ---------------------------------------------------------------------------
// Actor 信封
// ---------------------------------------------------------------------------

private fun ok(body: Map<String, Any?>): List<Map<String, Any?>> = listOf(
    linkedMapOf(
        "type" to "text",
        "text" to encode(linkedMapOf("success" to true) + body),
    ),
)

private fun fail(code: String, message: String, suggestion: String? = null): List<Map<String, Any?>> =
    listOf(
        linkedMapOf(
            "type" to "text",
            "text" to encode(
                linkedMapOf(
                    "success" to false,
                    "error" to buildMap<String, Any?> {
                        put("code", code)
                        put("message", message)
                        if (suggestion != null) put("suggestion", suggestion)
                    },
                ),
            ),
        ),
    )
