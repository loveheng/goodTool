// 组合日历源（P2-⑦ source: system）：CalendarFeedProvider 的合并实现。
// 移植自 lib/service/composite_calendar_provider.dart（合并编排纯逻辑，端口同步化）。
//
// ICS 订阅源（ics 端口实现）与系统日历（SystemCalendarPort）双路合并：
//   - D1 固定排序 `start → uid`（合并后统一排序，跨源可重放）；
//   - G4 复合键：系统源事件 uid 统一加 `system:` 前缀（跨源防碰撞，同 ICS 口径）；
//   - E 拍板脱敏：系统源 location / description 复用 maskPii（与 ICS 路同口径）；
//   - **部分失败不静默**：系统源失败（未授权 / 引擎缺位）不拖垮 ICS 结果，
//     以 `warnings`（机器码 + 文案）显式透出——不静默返空，也不假装查到。
//
// U12a：脱敏开关经 [maskPiiEnabled] 注入（读 KV 的闭包）——本类不持存储；
// 缺省 null = 开（保护性缺省，与 piiMaskEnabledBy 同语义）。
package com.goodhub.goodtools.core.calendar

import com.goodhub.goodtools.core.ics.maskPii

class CompositeCalendarProvider(
    private val ics: CalendarFeedProvider,
    /** null = 系统源未注入（query 出 ERR_CALENDAR_SOURCE_UNAVAILABLE warning，fail-closed）。 */
    private val system: SystemCalendarPort? = null,
    /** 脱敏开关解析（U12a；null = 开，保护性缺省）。 */
    private val maskPiiEnabled: (() -> Boolean)? = null,
) : CalendarFeedProvider {

    override fun query(
        rangeStart: String,
        rangeEnd: String,
        timezone: String?,
        feedIds: List<String>?,
        includeSystem: Boolean,
    ): CalendarQueryResult {
        val wantedSystem = feedIds != null && feedIds.contains(K_SYSTEM_CALENDAR_FEED_ID)
        val icsOnlyIds = feedIds?.filter { it != K_SYSTEM_CALENDAR_FEED_ID }
        // feedIds 显式点名（非空且不含 system）= 不要系统源；includeSystem=false 硬开关同效。
        val querySystem = includeSystem && (feedIds == null || feedIds.isEmpty() || wantedSystem)

        val warnings = mutableListOf<Map<String, Any?>>()
        if (includeSystem && system == null) {
            warnings.add(warn(CalendarErr.sourceUnavailable, "系统日历源未注入"))
        }
        val icsResult = ics.query(
            rangeStart = rangeStart,
            rangeEnd = rangeEnd,
            timezone = timezone,
            feedIds = icsOnlyIds,
            includeSystem = false,
        )
        warnings.addAll(icsResult.warnings)
        val out = icsResult.events.toMutableList()

        val port = system
        if (querySystem && port != null) {
            try {
                val raw = port.readEvents(rangeStart, rangeEnd)
                // U12a：系统路与 ICS 路同一开关语义（每次查询现读；null 解析器 = 开）。
                val mask = maskPiiEnabled?.invoke() ?: true
                out.addAll(raw.map { toEvent(it, mask) })
            } catch (e: CalendarFeedException) {
                warnings.add(warn(e.code, e.message ?: "", e.suggestion))
            }
        }

        // D1 固定排序 start → uid（合并后统一排序，跨源可重放）。
        out.sortWith(compareBy({ it.start }, { it.uid }))
        return CalendarQueryResult(out, warnings)
    }

    /** 子源失败警告；`suggestion` 为自愈指引（值空感知——空则整键省略，结构向后兼容）。 */
    private fun warn(
        code: String,
        message: String,
        suggestion: String? = null,
    ): Map<String, Any?> = buildMap {
        put("source", K_SYSTEM_CALENDAR_FEED_ID)
        put("code", code)
        put("message", message)
        if (suggestion != null) put("suggestion", suggestion)
    }

    override fun feeds(): List<CalendarFeed> {
        val icsFeeds = ics.feeds()
        if (system == null) return icsFeeds
        return icsFeeds + CalendarFeed(
            id = K_SYSTEM_CALENDAR_FEED_ID,
            name = "系统日历",
            url = "local://system",
            refreshMin = 0,
            status = "ok",
        )
    }

    override fun refresh(feedId: String?): Int {
        // 系统日历实时读取，无刷新语义：显式点名 'system' → 刷新 0 源（不冒充成功）。
        if (feedId == K_SYSTEM_CALENDAR_FEED_ID) return 0
        return ics.refresh(feedId)
    }

    /** 原始事件 → CalendarEvent（脱敏 + G4 复合键 + D2 视图字段）。
     *
     * 同一事件跨天 RRULE 在平台层回传多实例，uid 需带 start 消重：`system:<uid>:<start>`。
     */
    private fun toEvent(r: SystemCalendarRawEvent, mask: Boolean): CalendarEvent =
        CalendarEvent(
            uid = "$K_SYSTEM_CALENDAR_FEED_ID:${r.uid}:${r.start}",
            title = r.title,
            start = r.start,
            end = r.end,
            isAllDay = r.isAllDay,
            // U12a：开关关 = 原文透出；开/未设置 = maskPii 默认档。
            location = if (mask) maskPii(r.location) else r.location,
            description = if (mask) maskPii(r.description) else r.description,
            source = K_SYSTEM_CALENDAR_FEED_ID,
            feedId = K_SYSTEM_CALENDAR_FEED_ID,
            feedName = r.calendarName,
            isCached = false,
        )
}
