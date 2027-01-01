// system_pim 领域网关适配层（P1d，移植自 lib/tools/system_pim_tool.dart）：
// 注册 product/calendar.md 定义的 **14 个原子动作**，action 名原样沿用能力文档，
// 不改名、不自造（G1）——「文档表格第一列」与本文件 register 列表可机械对账（单测已钉死）。
//
// 档位：5 个 W 档（subscribe / unsubscribe / refresh / marker_add / marker_delete，
// **只 buildCommand**，鉴权与派发由 CategoryTool 网关层统一执行——G3 / 无头红线 R7）
// + 9 个 R 档。
//
// **落地进度**：纯函数 3 档（date_calc / date_diff / workdays_between）+ 农历 2 档
// （resolve_date / month_grid / marker_list 的农历分支，cn.6tail:lunar）+ 时区 1 档
// （tz_convert，java.time，B3/B4/B5）；ICS 3 档（query / feeds / refresh）经
// CalendarFeedProvider 注入；标记 2 档经 CalendarMarkerStore 注入；缺源时按
// fail-closed 返 ERR_CALENDAR_SOURCE_UNAVAILABLE（不假上线）。
// `calendar_query` 的系统源经 CompositeCalendarProvider 双路合并落地（阶段 2 平台层）。
//
// **JVM 同步化**（模块 #6/#7 同一裁决）。
package com.goodhub.goodtools.core.tools

import com.goodhub.goodtools.core.action.CalendarMarkerAddCommand
import com.goodhub.goodtools.core.action.CalendarMarkerDeleteCommand
import com.goodhub.goodtools.core.action.CalendarRefreshCommand
import com.goodhub.goodtools.core.action.CalendarSubscribeCommand
import com.goodhub.goodtools.core.action.CalendarUnsubscribeCommand
import com.goodhub.goodtools.core.action.Command
import com.goodhub.goodtools.core.action.CommandGateway
import com.goodhub.goodtools.core.calendar.CalendarErr
import com.goodhub.goodtools.core.calendar.CalendarFeedProvider
import com.goodhub.goodtools.core.calendar.CalendarMarkerStore
import com.goodhub.goodtools.core.calendar.CALENDAR_MAX_RANGE_DAYS
import com.goodhub.goodtools.core.calendar.EmptyHolidayProvider
import com.goodhub.goodtools.core.calendar.HolidayProvider
import com.goodhub.goodtools.core.calendar.MarkerMath
import com.goodhub.goodtools.core.calendar.DateMath
import com.goodhub.goodtools.core.calendar.DeviceTimezoneProvider
import com.goodhub.goodtools.core.calendar.LunarMath
import com.goodhub.goodtools.core.calendar.LunarMathException
import com.goodhub.goodtools.core.calendar.ResolveException
import com.goodhub.goodtools.core.calendar.ResolveExpression
import com.goodhub.goodtools.core.calendar.DateFmt
import com.goodhub.goodtools.core.calendar.TzMath
import com.goodhub.goodtools.core.calendar.TzMathException
import com.goodhub.goodtools.core.calendar.UtcTimezoneProvider
import com.goodhub.goodtools.core.calendar.CALENDAR_MAX_REFRESH_MIN
import com.goodhub.goodtools.core.calendar.CALENDAR_MIN_REFRESH_MIN
import com.goodhub.goodtools.core.calendar.CALENDAR_DEFAULT_REFRESH_MIN
import com.goodhub.goodtools.core.calendar.guardCalendarUrl
import com.goodhub.goodtools.core.mcp.CategoryTool
import com.goodhub.goodtools.core.mcp.SubAction
import com.goodhub.goodtools.core.mcp.SubActionResult
import com.goodhub.goodtools.core.mcp.ToolVisibility
import com.goodhub.goodtools.core.action.parseBool
import com.goodhub.goodtools.core.action.parseDouble
import com.goodhub.goodtools.core.action.parseInt
import com.goodhub.goodtools.core.mcp.encode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** 公开入口：构建 `system_pim` 领域网关（日历 + 标记 + 时间推演）。
 *
 * [gateway] 为写门禁端口（W 档必经）；[feeds] / [markers] 为真实源，
 * 缺省 null ⇒ 相关 R 档 fail-closed；[holidays] 默认 **空表**
 * （EmptyHolidayProvider：workdays 仅跳过周末，不编造官方放假 / 补班判断），
 * 实际由装配注入 ICS 驱动的 IcsHolidayProvider。内置 2026 表
 * （CnHolidayProvider.cnHolidayBundled）仍保留为可注入的确定性表 / OTA 种子。
 *
 * [ToolVisibility.SHARED]：本域属四大聚合工具之一，声明允许宿主收进共享面。
 */
fun buildSystemPimTool(
    gateway: CommandGateway,
    feeds: CalendarFeedProvider? = null,
    markers: CalendarMarkerStore? = null,
    holidays: HolidayProvider = EmptyHolidayProvider(),
    deviceTz: DeviceTimezoneProvider = UtcTimezoneProvider(),
): CategoryTool {
    val cat = CategoryTool(
        categoryName = "system_pim",
        categoryDescription = "日历基准 + 重要事件标记 + 时间推演：区间事件查询（展开 RRULE）、订阅源管理、" +
            "整月网格（恒定 42 格）、相对日期消歧、工作日与节假日推演、时区投影。" +
            "定位是「看」与「算」，**不做独立会议 / 日程管理**（参会人、会议链接由独立日程 App 承接）。" +
            "写操作（订阅 / 退订 / 刷新 / 增删标记）属用户委托写，须会话已鉴权。",
        commandGateway = gateway,
        visibility = ToolVisibility.SHARED,
        // SDK 0.2.0 annotations：含 W 档写子操作（订阅/退订/刷新/标记增删，其中
        // marker delete 为删除类），不作只读声明，声明可能破坏性。
        destructiveHint = true,
    )
    // R 档 · 纯函数
    cat.register(CalendarDateCalcSub(holidays))
    cat.register(CalendarDateDiffSub(holidays))
    cat.register(CalendarWorkdaysBetweenSub(holidays))
    // R 档 · 真实源注入（ICS / 标记存储；缺省 null ⇒ fail-closed）
    cat.register(CalendarQuerySub(feeds))
    cat.register(CalendarFeedsSub(feeds))
    cat.register(CalendarMonthGridSub(markers, holidays))
    cat.register(CalendarResolveDateSub(holidays))
    cat.register(CalendarMarkerListSub(markers, holidays))
    cat.register(CalendarTzConvertSub(deviceTz))
    cat.register(TimeNowSub(holidays, deviceTz))
    // W 档 · 只构造命令
    cat.register(CalendarSubscribeSub())
    cat.register(CalendarUnsubscribeSub())
    cat.register(CalendarRefreshSub())
    cat.register(CalendarMarkerAddSub())
    cat.register(CalendarMarkerDeleteSub())
    return cat
}

// ---------------------------------------------------------------------------
// 出参与错误口径（err/jsonSuccess 复用 MathTool.kt 包级实现）
// ---------------------------------------------------------------------------

/** 源未注入的统一定价（fail-closed，standards §1.2）。 */
private fun unavailable(what: String): SubActionResult = err(
    CalendarErr.sourceUnavailable,
    "$what 尚未接入真实源",
    suggestion = "当前可先用 date_calc / date_diff / workdays_between 三个纯函数能力",
)

private fun pimErr(code: String, message: String, suggestion: String? = null): SubActionResult {
    val d = LinkedHashMap<String, Any?>()
    d["code"] = code
    d["message"] = message
    if (suggestion != null) d["suggestion"] = suggestion
    return SubActionResult.structuredError(code, message, d)
}

// ---------------------------------------------------------------------------
// R 档 · 时间推演三件套（F1 纯函数，确定性）
// ---------------------------------------------------------------------------

/** calendar_date_calc：自然日 / 工作日推算（F2 组合顺序）。 */
internal class CalendarDateCalcSub(private val holidays: HolidayProvider) : SubAction {
    override val name = "calendar_date_calc"

    override val description =
        "自然日 / 工作日推算：给定基准日与增量，算出目标日期与是否工作日。" +
            "delta 支持 days / months / workdays / hours；同时传入多个时按 " +
            "days → months → workdays → hours 顺序依次应用（months 加法按月末 clamp：" +
            "1/31 + 1 月 = 2/28，不滚到 3/3）。工作日跳跃跳过周六日与法定节假日，" +
            "调休补班日计入工作日。"

    override val paramSignature =
        "calendar_date_calc(baseDate: string, delta: {days?, months?, workdays?, hours?}) [必填: baseDate, delta]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val base = DateMath.parseDate(params["baseDate"] as? String)
            ?: return pimErr(
                "MISSING_ARGUMENT",
                "缺少或非法 baseDate：${params["baseDate"]}（须为 YYYY-MM-DD，如 2026-10-20）",
            )
        val raw = params["delta"]
        if (raw !is Map<*, *>) {
            return pimErr("MISSING_ARGUMENT", "缺少 delta 对象 {days?, months?, workdays?, hours?}")
        }
        val spec = LinkedHashMap<String, Int>()
        for (k in listOf("days", "months", "workdays", "hours")) {
            val v = raw[k] ?: continue
            val n = parseInt(v)
                ?: return pimErr("INVALID_ARGUMENT", "delta.$k 不是合法整数：$v")
            spec[k] = n
        }
        if (spec.isEmpty()) {
            return pimErr(
                "MISSING_ARGUMENT", "delta 至少需要一个字段",
                suggestion = "例：{\"days\": 3} 或 {\"workdays\": 5}",
            )
        }

        // date_calc 只涉日期成分：以当日零点进出 addDelta（F2 组合顺序不变）。
        val target = DateMath.addDelta(
            base.atStartOfDay(),
            days = spec["days"] ?: 0,
            months = spec["months"] ?: 0,
            workdays = spec["workdays"] ?: 0,
            hours = spec["hours"] ?: 0,
            holidays = holidays,
        ).toLocalDate()
        val lo = if (target.isBefore(base)) target else base
        val hi = if (target.isBefore(base)) base else target
        return jsonSuccess(
            linkedMapOf(
                "success" to true,
                "targetDate" to DateMath.fmt(target),
                "isWorkday" to DateMath.isWorkday(target, holidays),
                "passedWorkdays" to DateMath.workdays(lo, hi, holidays),
                "passedHolidays" to DateMath.holidaysIn(lo, hi, holidays),
                "timezone" to "UTC",
                "holidayTableVersion" to holidays.version,
            ),
        )
    }
}

/** calendar_date_diff：精确跨度与工作日统计（F4）。 */
internal class CalendarDateDiffSub(private val holidays: HolidayProvider) : SubAction {
    override val name = "calendar_date_diff"

    override val description =
        "计算两日期之间的总天数、工作日数与**成分跨度**（years/months/days/hours）。" +
            "跨度严格按日期成分计算（不用毫秒相除），大小月与闰年天然正确；" +
            "excludeWeekends 与 excludeHolidays 两个开关独立生效。"

    override val paramSignature =
        "calendar_date_diff(startDate: string, endDate: string, " +
            "excludeWeekends?: bool, excludeHolidays?: bool) [必填: startDate, endDate]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val start = DateMath.parseDate(params["startDate"] as? String)
        val end = DateMath.parseDate(params["endDate"] as? String)
        if (start == null || end == null) {
            return pimErr(
                "MISSING_ARGUMENT",
                "startDate / endDate 须为合法 YYYY-MM-DD（start=${params["startDate"]}, end=${params["endDate"]}）",
            )
        }
        val excludeWeekends = flag(params["excludeWeekends"])
        val excludeHolidays = flag(params["excludeHolidays"])
        if (excludeWeekends == null || excludeHolidays == null) {
            return pimErr("INVALID_ARGUMENT", "excludeWeekends / excludeHolidays 须为布尔或 \"true\"/\"false\"")
        }
        val span = DateMath.span(start.atStartOfDay(), end.atStartOfDay())
        return jsonSuccess(
            linkedMapOf(
                "success" to true,
                "totalDays" to DateMath.totalDays(start, end),
                "workdays" to countWorkdays(start, end, excludeWeekends, excludeHolidays, holidays),
                "span" to linkedMapOf(
                    "years" to span.years,
                    "months" to span.months,
                    "days" to span.days,
                    "hours" to span.hours,
                ),
                "timezone" to "UTC",
                "holidayTableVersion" to holidays.version,
            ),
        )
    }
}

/** calendar_workdays_between：区间节假日 / 调休补班明细透视。 */
internal class CalendarWorkdaysBetweenSub(private val holidays: HolidayProvider) : SubAction {
    override val name = "calendar_workdays_between"

    override val description =
        "区间工作日明细透视：返回总天数、工作日数，并**展开**区间内的法定节假日与" +
            "调休补班（周末上班）明细，供拼假策略 / 工期推演，避免逐日往返查询的 Token 损耗。" +
            "工作日 = 调休补班 > 法定节假日 > 周末 的优先级判定。"

    override val paramSignature =
        "calendar_workdays_between(startDate: string, endDate: string) [必填: startDate, endDate]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val start = DateMath.parseDate(params["startDate"] as? String)
        val end = DateMath.parseDate(params["endDate"] as? String)
        if (start == null || end == null) {
            return pimErr(
                "MISSING_ARGUMENT",
                "startDate / endDate 须为合法 YYYY-MM-DD（start=${params["startDate"]}, end=${params["endDate"]}）",
            )
        }
        val lo = if (start.isBefore(end)) start else end
        val hi = if (start.isBefore(end)) end else start
        return jsonSuccess(
            linkedMapOf(
                "success" to true,
                "totalDays" to DateMath.totalDays(lo, hi),
                "workdays" to DateMath.workdays(lo, hi, holidays),
                "holidays" to DateMath.holidaysIn(lo, hi, holidays),
                "adjustments" to DateMath.adjustmentsIn(lo, hi, holidays),
                "timezone" to "UTC",
                "holidayTableVersion" to holidays.version,
            ),
        )
    }
}

/** 工作日计数（F4：两个开关独立）。 */
private fun countWorkdays(
    start: LocalDate,
    end: LocalDate,
    excludeWeekends: Boolean,
    excludeHolidays: Boolean,
    holidays: HolidayProvider,
): Int {
    var count = 0
    var cur = start
    while (!cur.isAfter(end)) {
        val ds = DateMath.fmt(cur)
        var adjustedWorkday = false
        var holiday = false
        for (e in holidays.between(ds, ds)) {
            if (e.date != ds) continue
            if (e.type == "workday") adjustedWorkday = true
            if (e.type == "holiday") holiday = true
        }
        val weekend = cur.dayOfWeek == DayOfWeek.SATURDAY || cur.dayOfWeek == DayOfWeek.SUNDAY
        // 调休补班优先级最高：即便在周末也计入工作日（国务院把该周末变成了工作日）。
        var isWork = adjustedWorkday || (!weekend && !holiday)
        // excludeWeekends 的语义是「周六日一律不计」——显式要求排除周末时，
        // 落在周末的调休补班同样不计（与 workdays_between 的口径差异已写在描述里）。
        if (excludeWeekends && weekend) isWork = false
        if (!adjustedWorkday && excludeHolidays && holiday) isWork = false
        if (isWork) count++
        cur = cur.plusDays(1)
    }
    return count
}

/** 宽容布尔解析：不可解析返回 null（由调用方转带码错误，**不取默认值兜底**）。 */
private fun flag(raw: Any?): Boolean? = if (raw == null) false else parseBool(raw)

// ---------------------------------------------------------------------------
// R 档 · 真实源（fail-closed）
// ---------------------------------------------------------------------------

internal class CalendarQuerySub(private val feeds: CalendarFeedProvider?) : SubAction {
    override val name = "calendar_query"

    override val description =
        "按区间查询日历事件（展开 RRULE，含脱敏）：合并系统日历与已订阅的公共 ICS " +
            "（节假日 / 调休 / 节气 / 公共赛事）。跨度硬上限 90 天，超限报 ERR_RANGE_TOO_WIDE；" +
            "结果按 startTime → uid 固定排序，保证同输入可重放。"

    override val paramSignature =
        "calendar_query(rangeStart: string, rangeEnd: string, timezone?: string, " +
            "feedIds?: string[], includeSystem?: bool, limit?: int) [必填: rangeStart, rangeEnd]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val start = DateMath.parseDate(params["rangeStart"] as? String)
        val end = DateMath.parseDate(params["rangeEnd"] as? String)
        if (start == null || end == null) {
            return pimErr(
                "MISSING_ARGUMENT",
                "rangeStart / rangeEnd 须为合法 YYYY-MM-DD（start=${params["rangeStart"]}, end=${params["rangeEnd"]}）",
            )
        }
        if (DateMath.totalDays(start, end) > CALENDAR_MAX_RANGE_DAYS) {
            return pimErr(
                CalendarErr.rangeTooWide,
                "查询跨度 ${DateMath.totalDays(start, end)} 天超过上限 $CALENDAR_MAX_RANGE_DAYS 天",
                suggestion = "缩小区间后重试（本工具不做静默截断，避免你误以为拿到全量）",
            )
        }
        val provider = feeds ?: return unavailable("日历事件源（ICS / 系统日历）")
        val cap = when (val limit = capOf(params["limit"])) {
            is Int -> limit
            else -> return pimErr("INVALID_ARGUMENT", limit as String)
        }
        // includeSystem：缺省 true（合并系统日历与 ICS）；显式传入须可解析（不静默兜底）。
        val includeSystem: Boolean = if (params["includeSystem"] == null) {
            true
        } else {
            parseBool(params["includeSystem"])
                ?: return pimErr("INVALID_ARGUMENT", "includeSystem 须为布尔值：${params["includeSystem"]}")
        }

        val result = try {
            provider.query(
                rangeStart = DateMath.fmt(start),
                rangeEnd = DateMath.fmt(end),
                timezone = params["timezone"] as? String,
                feedIds = stringList(params["feedIds"]),
                includeSystem = includeSystem,
            )
        } catch (e: com.goodhub.goodtools.core.calendar.CalendarFeedException) {
            // 源层机器码透出（区间超限 / 拉取失败 / 解析失败），不静默返空。
            return pimErr(e.code, e.message ?: "", suggestion = e.suggestion)
        }

        val events = result.events
        val take = if (cap == 0) events.size else cap
        return jsonSuccess(
            linkedMapOf(
                "success" to true,
                "events" to events.take(take).map { it.toJson() },
                "hasMore" to (events.size > take),
                "timezone" to "UTC",
                // 子源部分失败显式透出（如系统日历未授权 ERR_CALENDAR_PERMISSION）：
                // ICS 结果照常返回，但 Agent 必须知道哪些源缺席——不静默降级。
                "warnings" to result.warnings,
            ),
        )
    }
}

internal class CalendarFeedsSub(private val feeds: CalendarFeedProvider?) : SubAction {
    override val name = "calendar_feeds"

    override val description =
        "列出全部日历源：系统日历与已订阅的在线 ICS，含刷新周期、上次同步时间与状态。"

    override val paramSignature = "calendar_feeds()"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val provider = feeds ?: return unavailable("订阅源清单")
        return jsonSuccess(
            linkedMapOf(
                "success" to true,
                "feeds" to provider.feeds().map { it.toJson() },
            ),
        )
    }
}

internal class CalendarMonthGridSub(
    private val markers: CalendarMarkerStore?,
    private val holidays: HolidayProvider,
) : SubAction {
    override val name = "calendar_month_grid"

    override val description =
        "整月网格（恒定 42 格 = 6 行 × 7 列）：每格含农历角标（初一显月名）、" +
            "节气名、是否工作日、节假日 / 调休补班 / 节气 badge 与当日标记数，" +
            "供 UI 绘制与整月自省。firstDayOfWeek 决定列起始（默认 1 = 周一），" +
            "避免中 / 欧首日习惯差异导致整列错位。"

    override val paramSignature =
        "calendar_month_grid(year: int, month: int, firstDayOfWeek?: int, timezone?: string) [必填: year, month]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val year = parseInt(params["year"])
        val month = parseInt(params["month"])
        if (year == null || month == null || month < 1 || month > 12) {
            return pimErr("INVALID_ARGUMENT", "year / month 非法（month 取 1~12）：$year-$month")
        }
        val firstDayOfWeek = if (params["firstDayOfWeek"] == null) {
            1
        } else {
            parseInt(params["firstDayOfWeek"])
        }
        if (firstDayOfWeek == null || firstDayOfWeek < 1 || firstDayOfWeek > 7) {
            return pimErr("INVALID_ARGUMENT", "firstDayOfWeek 须为 1（周一）~ 7（周日）：${params["firstDayOfWeek"]}")
        }
        val store = markers ?: return unavailable("标记存储源（月网格）")
        val monthStart = LocalDate.of(year, month, 1)
        val monthEnd = monthStart.plusMonths(1).minusDays(1)
        val markersList = store.list(rangeStart = DateMath.fmt(monthStart), rangeEnd = DateMath.fmt(monthEnd))
        val expanded = MarkerMath.expand(markersList, monthStart, monthEnd)
        return jsonSuccess(
            linkedMapOf(
                "success" to true,
                "days" to MarkerMath.monthGrid(year, month, firstDayOfWeek, holidays, expanded),
                "holidayTableVersion" to holidays.version,
            ),
        )
    }
}

internal class CalendarResolveDateSub(private val holidays: HolidayProvider) : SubAction {
    override val name = "calendar_resolve_date"

    override val description =
        "相对日期消歧（纯函数）：把 \"next_friday\" / \"today+3\" / \"q4_start\" / " +
            "\"lunar:2026-08-15\"（闰月 \"lunar:2025-闰6-15\"）/ \"mid_autumn\"（节日别名，" +
            "可带年份如 mid_autumn:2027）等表达式解析为确定公历日期，杜绝 LLM 自算幻觉。" +
            "相对型表达式与不带年份的别名必须传 baseDate（实现内不取当前时间，" +
            "基准日由入参显式注入，同输入恒同输出）。"

    override val paramSignature =
        "calendar_resolve_date(expression: string, baseDate?: string, timezone?: string) [必填: expression]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val base = if (params["baseDate"] == null) {
            null
        } else {
            DateMath.parseDate(params["baseDate"] as? String)
                ?: return pimErr("INVALID_ARGUMENT", "baseDate 须为合法 YYYY-MM-DD：${params["baseDate"]}")
        }
        val resolved = try {
            ResolveExpression.resolve(params["expression"] as? String, baseDate = base)
        } catch (e: ResolveException) {
            return pimErr(e.code, e.message ?: "", suggestion = e.suggestion)
        } catch (e: LunarMathException) {
            return pimErr("INVALID_ARGUMENT", e.message ?: "")
        }
        val lunar = LunarMath.describe(resolved.date)
        return jsonSuccess(
            buildMap<String, Any?> {
                put("success", true)
                put("resolvedDate", DateFmt.fmt(resolved.date))
                put("weekday", "周${"一二三四五六日"[resolved.date.dayOfWeek.value - 1]}")
                put("lunar", lunar.fullText)
                if (lunar.solarTerm.isNotEmpty()) put("solarTerm", lunar.solarTerm)
                put("isWorkday", DateMath.isWorkday(resolved.date, holidays))
                put("description", resolved.description)
                put("holidayTableVersion", holidays.version)
            },
        )
    }
}

internal class CalendarMarkerListSub(
    private val markers: CalendarMarkerStore?,
    private val holidays: HolidayProvider,
) : SubAction {
    override val name = "calendar_marker_list"

    override val description =
        "查询区间内的重要事件标记（生日 / 纪念日 / 里程碑），按年自动展开各周年实例，" +
            "并给出倒计时天数与周年数；农历标记经农历引擎对齐到对应公历日再展开，" +
            "闰月按标记的 leapPolicy 三策略处理。" +
            "daysRemaining 以 rangeStart 为基准日（不用系统当天，保证可重放）；" +
            "平年 02-29 对齐 02-28 并标 approximate。"

    override val paramSignature =
        "calendar_marker_list(rangeStart: string, rangeEnd: string, category?: string) [必填: rangeStart, rangeEnd]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val start = DateMath.parseDate(params["rangeStart"] as? String)
        val end = DateMath.parseDate(params["rangeEnd"] as? String)
        if (start == null || end == null) {
            return pimErr(
                "MISSING_ARGUMENT",
                "rangeStart / rangeEnd 须为合法 YYYY-MM-DD（start=${params["rangeStart"]}, end=${params["rangeEnd"]}）",
            )
        }
        val store = markers ?: return unavailable("标记存储源（markers）")
        val raw = store.list(
            rangeStart = DateMath.fmt(start),
            rangeEnd = DateMath.fmt(end),
            category = optStr(params["category"]),
        )
        return jsonSuccess(
            linkedMapOf(
                "success" to true,
                "markers" to MarkerMath.expand(raw, start, end),
                "holidayTableVersion" to holidays.version,
            ),
        )
    }
}

/** calendar_tz_convert：时区投影 / 世界时钟（F5，java.time 落地）。 */
internal class CalendarTzConvertSub(private val deviceTz: DeviceTimezoneProvider) : SubAction {
    override val name = "calendar_tz_convert"

    override val description =
        "时区投影 / 世界时钟：把某时刻从 fromTz 投影到 toTz，返回目标时间" +
            "（ISO 8601 带显式 offset）、offset 与 DST 是否生效（B3/B4），" +
            "避免 Agent 自算夏令时。datetime 无时区信息时按 fromTz 墙钟解释；" +
            "fromTz / toTz 缺省走 B1 基准链（设备时区，缺省 UTC）。"

    override val paramSignature =
        "calendar_tz_convert(datetime: string, fromTz?: string, toTz?: string) [必填: datetime]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val fromName = optStr(params["fromTz"]) ?: deviceTz.timezone
        val toName = optStr(params["toTz"]) ?: deviceTz.timezone
        val fromLoc: ZoneId
        val toLoc: ZoneId
        try {
            fromLoc = TzMath.resolveLocation(fromName)
            toLoc = TzMath.resolveLocation(toName)
        } catch (e: TzMathException) {
            return pimErr("INVALID_ARGUMENT", e.message ?: "", suggestion = "IANA 时区名如 Asia/Shanghai、America/New_York、UTC")
        }
        val instant = try {
            TzMath.parseInput(params["datetime"] as? String, fromLoc)
        } catch (e: TzMathException) {
            return pimErr("INVALID_ARGUMENT", e.message ?: "")
        }
        val out = TzMath.project(instant, toLoc)
        return jsonSuccess(
            linkedMapOf<String, Any?>(
                "success" to true,
                "fromTimezone" to fromName,
                "target" to out.target,
                "offset" to out.offset,
                "offsetMinutes" to out.offsetMinutes,
                "abbreviation" to out.abbreviation,
                "dstActive" to out.dstActive,
                "timezone" to out.timezone,
            ),
        )
    }
}

// ---------------------------------------------------------------------------
// time_now：当前时刻锚点（设备时间 + 时区 + 工作日/节假日上下文）
// ---------------------------------------------------------------------------

/** time_now（R 档）：Agent 无时钟——一切「今天 / 现在」类判断必须先取本时刻，
 *  严禁用训练数据里的日期推算（防编造）。与 tz_convert 共用 B1 基准链与
 *  holidayTableVersion 口径；工作日判定 = DateMath.isWorkday（调休补班 > 法定
 *  节假日 > 周末），空表时仅跳过周末（不编造放假判断）。
 */
internal class TimeNowSub(
    private val holidays: HolidayProvider,
    private val deviceTz: DeviceTimezoneProvider,
) : SubAction {
    override val name = "time_now"

    override val description =
        "获取当前时刻锚点：设备现时在指定时区的投影（ISO 8601 带显式 offset）、" +
            "epoch 毫秒、当天日期与星期、是否工作日及节假日/调休名。" +
            "任何涉及「今天 / 现在 / 还剩几天」的计算都应先调用本动作取当前时刻，" +
            "不要用你自己记忆中的日期推算（会编造）。timezone 缺省为设备时区（缺省 UTC）。"

    override val paramSignature = "time_now(timezone?: string) [全可选]"

    override fun execute(params: Map<String, Any?>): SubActionResult {
        val tzName = optStr(params["timezone"]) ?: deviceTz.timezone
        val loc: ZoneId = try {
            TzMath.resolveLocation(tzName)
        } catch (e: TzMathException) {
            return pimErr("INVALID_ARGUMENT", e.message ?: "", suggestion = "IANA 时区名如 Asia/Shanghai、America/New_York、UTC")
        }
        val now = ZonedDateTime.now(loc)
        val date = DateMath.fmt(now.toLocalDate())
        val isWorkday = DateMath.isWorkday(now.toLocalDate(), holidays)
        // 节假日/调休名：仅当表内有当日条目时回写（空表 = 只有周末口径，不编造）。
        var holidayName: String? = null
        for (e in holidays.between(date, date)) {
            if (e.date != date) continue
            holidayName = if (e.type == "workday") "${e.name}（调休补班）" else e.name
        }
        val dstActive = loc.rules.isDaylightSavings(now.toInstant())
        return jsonSuccess(
            buildMap<String, Any?> {
                put("success", true)
                put("now", TzMath.fmtIso(now))
                put("epochMs", now.toInstant().toEpochMilli())
                put("timezone", loc.id)
                put("offset", TzMath.fmtOffset(now.offset))
                put("dstActive", dstActive)
                put("date", date)
                put("time", String.format("%02d:%02d:%02d", now.hour, now.minute, now.second))
                put("weekday", "周${"一二三四五六日"[now.dayOfWeek.value - 1]}")
                put("isWorkday", isWorkday)
                if (holidayName != null) put("holidayName", holidayName)
                put("holidayTableVersion", holidays.version)
            },
        )
    }
}

// ---------------------------------------------------------------------------
// W 档（用户委托写）：只构造命令，派发与鉴权由网关层执行（G3 / R7）
// ---------------------------------------------------------------------------

/** W 档基类：execute 恒抛（R 档入口对 W 档物理不可达），isWrite 恒 true。 */
internal abstract class PimWriteSub : SubAction {
    override val isWrite: Boolean
        get() = true

    override fun execute(params: Map<String, Any?>): SubActionResult =
        throw UnsupportedOperationException("W 档子操作不得直接 execute")
}

internal class CalendarSubscribeSub : PimWriteSub() {
    override val name = "calendar_subscribe"

    override fun validate(params: Map<String, Any?>): SubActionResult? {
        // SSRF / HTTPS 护栏（安全关键，G6 前置）：Actor 内仍会复检一次。
        val guard = guardCalendarUrl(params["url"])
        if (!guard.ok) return pimErr(guard.code!!, guard.message!!)
        val refresh = params["refreshMin"]
        if (refresh != null) {
            val n = (refresh as? Int) ?: refresh.toString().toIntOrNull()
            if (n == null || n < CALENDAR_MIN_REFRESH_MIN || n > CALENDAR_MAX_REFRESH_MIN) {
                return pimErr(
                    "INVALID_ARGUMENT",
                    "refreshMin 须为 $CALENDAR_MIN_REFRESH_MIN~$CALENDAR_MAX_REFRESH_MIN 分钟：$refresh",
                    suggestion = "默认 $CALENDAR_DEFAULT_REFRESH_MIN（12 小时）",
                )
            }
        }
        return null
    }

    override val description =
        "订阅一个通用 / 公共在线 ICS 源（节假日、调休、节气、公共赛事等只读事件）。" +
            "同 url 幂等；URL 须为调用方显式传入，服务端强制 HTTPS 并拒绝回环 / 私网地址（SSRF 护栏）。"

    override val paramSignature = "calendar_subscribe(url: string, name?: string, refreshMin?: int) [必填: url]"

    override fun buildCommand(params: Map<String, Any?>) = CalendarSubscribeCommand(params)
}

internal class CalendarUnsubscribeSub : PimWriteSub() {
    override val name = "calendar_unsubscribe"

    override fun validate(params: Map<String, Any?>): SubActionResult? {
        val feedId = params["feedId"]
        if (feedId !is String || feedId.isBlank()) {
            return pimErr("MISSING_ARGUMENT", "缺少必填参数 feedId")
        }
        return null
    }

    override val description =
        "移除一个已订阅的 ICS 源（仅作用于已存在的 feedId，可幂等返回 success）；" +
            "同时清空该源的缓存与上次同步时间。"

    override val paramSignature = "calendar_unsubscribe(feedId: string) [必填: feedId]"

    override fun buildCommand(params: Map<String, Any?>) = CalendarUnsubscribeCommand(params)
}

internal class CalendarRefreshSub : PimWriteSub() {
    override val name = "calendar_refresh"

    override val description =
        "强制即时同步指定订阅源（省略 feedId 则同步全部）。有最小刷新间隔与单源并发锁，" +
            "防循环调用打爆网络；超时回退上次缓存并标 isCached。"

    override val paramSignature = "calendar_refresh(feedId?: string) [全可选]"

    override fun buildCommand(params: Map<String, Any?>) = CalendarRefreshCommand(params)
}

internal class CalendarMarkerAddSub : PimWriteSub() {
    override val name = "calendar_marker_add"

    override fun validate(params: Map<String, Any?>): SubActionResult? {
        val originalDate = params["originalDate"]
        if (originalDate !is String || originalDate.isBlank()) {
            return pimErr("MISSING_ARGUMENT", "缺少必填参数 originalDate")
        }
        val full = Regex("^\\d{4}-\\d{2}-\\d{2}$").containsMatchIn(originalDate.trim())
        val partial = Regex("^\\d{2}-\\d{2}$").containsMatchIn(originalDate.trim())
        if (!full && !partial) {
            return pimErr("INVALID_ARGUMENT", "originalDate 须为 YYYY-MM-DD 或 MM-DD：$originalDate")
        }
        val title = params["title"]
        if (title !is String || title.isBlank()) {
            return pimErr("MISSING_ARGUMENT", "缺少必填参数 title")
        }
        val category = params["category"]
        if (category !is String || category !in setOf("birthday", "anniversary", "milestone")) {
            return pimErr("INVALID_ARGUMENT", "category 须为 birthday | anniversary | milestone：$category")
        }
        val baseYearRaw = params["baseYear"]
        if (baseYearRaw != null) {
            val n = (baseYearRaw as? Int) ?: baseYearRaw.toString().toIntOrNull()
            if (n == null) return pimErr("INVALID_ARGUMENT", "baseYear 不是合法整数")
        }
        if (!full && baseYearRaw == null) {
            // 「originalDate 是年份单一真相源」：无年份格式必须显式补 baseYear。
            return pimErr("MISSING_ARGUMENT", "originalDate 为无年份格式（$originalDate），必须显式传 baseYear")
        }
        val leap = params["leapPolicy"]
        if (leap != null && (leap !is String || leap !in setOf("ignoreLeap", "strictLeap", "followRegular"))) {
            return pimErr("INVALID_ARGUMENT", "leapPolicy 须为 ignoreLeap | strictLeap | followRegular：$leap")
        }
        return null
    }

    override val description =
        "添加重要事件标记（生日 / 纪念日 / 里程碑）。originalDate 为年份单一真相源：" +
            "传完整 YYYY-MM-DD 时自动派生 baseYear；传无年份格式（如 \"10-19\"）须显式补 baseYear。" +
            "isLunar 按农历对齐，闰月策略默认 ignoreLeap。"

    override val paramSignature =
        "calendar_marker_add(originalDate: string, title: string, category: " +
            "\"birthday\"|\"anniversary\"|\"milestone\", baseYear?: int, isAnnual?: bool, " +
            "isLunar?: bool, leapPolicy?: \"ignoreLeap\"|\"strictLeap\"|\"followRegular\") " +
            "[必填: originalDate, title, category]"

    override fun buildCommand(params: Map<String, Any?>) = CalendarMarkerAddCommand(params)
}

internal class CalendarMarkerDeleteSub : PimWriteSub() {
    override val name = "calendar_marker_delete"

    override fun validate(params: Map<String, Any?>): SubActionResult? {
        val markerId = params["markerId"]
        if (markerId !is String || markerId.isBlank()) {
            return pimErr("MISSING_ARGUMENT", "缺少必填参数 markerId")
        }
        return null
    }

    override val description =
        "删除一条重要事件标记（仅作用于用户自有标记，Agent 无权越权删他人数据）。"

    override val paramSignature = "calendar_marker_delete(markerId: string) [必填: markerId]"

    override fun buildCommand(params: Map<String, Any?>) = CalendarMarkerDeleteCommand(params)
}

private fun stringList(raw: Any?): List<String>? {
    if (raw !is List<*>) return null
    return raw.filterIsInstance<String>()
}

/** `limit` 解析：缺省返回 0（= 不限）；非正整数返回错误文案（**不静默兜底为全量**）。 */
private fun capOf(raw: Any?): Any {
    if (raw == null) return 0
    val n = parseInt(raw)
    if (n == null || n < 1) return "limit 须为正整数（缺省不限）"
    return n
}

/** 可选字符串入参：空白串按缺失处理（不把 `''` 当有效城市 / 分类）。 */
private fun optStr(raw: Any?): String? = (raw as? String)?.trim()?.ifEmpty { null }
