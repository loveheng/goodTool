// 重要事件标记周年推演（P2-⑥ 公历 + P2-③ 农历）：对齐 + 区间展开 + 月网格。
// 移植自 lib/tools/calendar/marker_math.dart。
//
// 纯 JVM（农历经 LunarMath 封装 cn.6tail:lunar，1900–2100 确定性换算）。
// **禁 now()**（F1）：`daysRemaining` 的基准日由调用方（工具层 rangeStart）显式注入。
package com.goodhub.goodtools.core.calendar

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 单次日展开上限（防一年 365 个「每日纪念日」把出参撑爆）。 */
const val MARKER_EXPANSION_CAP: Int = 64

/**
 * 展开实例。字段可空性对齐 Dart 出参的「整字段省略」语义：
 * - [date] 为 null 当且仅当 [lunarParseError] = true（农历解析失败条目）；
 * - [isLunar] 为 null = 公历实例（字段整段省略）；
 * - [approximate] 仅「平年 02-29 对齐 / 闰月回落平月」为 true，false 时整字段省略；
 * - [ordinalCount] 仅 birthday 场景出（第 N 个生日）。
 */
data class MarkerInstance(
    val id: String,
    val title: String,
    val category: String,
    val date: String? = null,
    val isLunar: Boolean? = null,
    val anniversaryCount: Int? = null,
    val ordinalCount: Int? = null,
    val daysRemaining: Int? = null,
    val approximate: Boolean? = null,
    val lunarParseError: Boolean = false,
    val note: String? = null,
)

/** 月网格单格（恒定 42 格）。 */
data class DayCell(
    val date: String,
    /** 农历角标：初一显月名 '八月'，其余显日 '十五'。 */
    val lunar: String,
    /** 仅节气日出（如 '霜降'），其余 null。 */
    val solarTerm: String?,
    val isWorkday: Boolean,
    /** holiday | adjusted_workday | solar_term | none（优先级：调休补班 > 法定节假日 > 节气）。 */
    val badge: String,
    val markerCount: Int,
    val isCurrentMonth: Boolean,
)

class MarkerMath {
    private constructor()

    companion object {
        /**
         * 公历周年对齐：把标记的月日落到 [year] 年。
         *
         * **02-29 平年统一对齐 02-28 并标 `approximate`**（calendar.md 明示；
         * 不静默按 3-01 算，那会把纪念日推到 3 月）。
         */
        fun resolveInYear(marker: CalendarMarker, year: Int): Pair<LocalDate, Boolean> {
            val src = DateMath.parseDate(marker.originalDate)!!
            var month = src.monthValue
            var day = src.dayOfMonth
            var approximate = false
            if (month == 2 && day == 29) {
                val last = LocalDate.of(year, 3, 1).minusDays(1).dayOfMonth
                if (last < 29) {
                    day = last
                    approximate = true
                }
            }
            return LocalDate.of(year, month, day) to approximate
        }

        /**
         * 区间展开：返回 `[from, to]`（含）内的周年实例列表。
         *
         * - 公历标记（`isLunar: false`）：见 [resolveInYear]（02-29 对齐 02-28）。
         * - 农历标记（`isLunar: true`）：经农历引擎对齐到对应公历日再展开，
         *   闰月按标记的 [CalendarMarker.leapPolicy] 三策略处理。
         * - 非年度标记（`isAnnual: false`）只在起始年当天出现一次。
         * - `daysRemaining` 以 [from] 为基准日（工具层注入 rangeStart，非系统今天）。
         */
        fun expand(markers: List<CalendarMarker>, from: LocalDate, to: LocalDate): List<MarkerInstance> {
            val out = mutableListOf<MarkerInstance>()
            for (m in markers) {
                if (m.isLunar) {
                    val lp = parseLunarDate(m.originalDate)
                    if (lp == null) {
                        // 解析失败的农历标记 fail-visible：不静默按公历算（会把日子错算约一个月），
                        // 也不静默丢弃（那会「假装没有这个标记」）。
                        out.add(
                            MarkerInstance(
                                id = m.id,
                                title = m.title,
                                category = m.category,
                                lunarParseError = true,
                                note = "农历日期无法解析（支持 1900–2100，格式 YYYY-MM-DD / YYYY-闰M-DD）",
                            ),
                        )
                        continue
                    }
                    expandLunar(m, lp, from, to, out)
                    continue
                }
                if (!m.isAnnual) {
                    val d = DateMath.parseDate(m.originalDate)!!
                    if (!d.isBefore(from) && !d.isAfter(to)) {
                        out.add(instance(m, d, d.year, false, from))
                    }
                    continue
                }
                // 年度标记：从「能落在区间内的最早年份」到 to.year。
                val lastYear = to.year
                var emitted = 0
                for (y in m.baseYear..lastYear) {
                    if (emitted >= MARKER_EXPANSION_CAP) break
                    val (date, approximate) = resolveInYear(m, y)
                    if (date.isBefore(from)) continue
                    if (date.isAfter(to)) break // 后续年份只会更晚
                    emitted++
                    // 生日场景：ordinalCount = targetYear − baseYear + 1（第 N 个生日）
                    val ordinal = if (m.category == "birthday") y - m.baseYear + 1 else null
                    out.add(instance(m, date, y, approximate, from, ordinalCount = ordinal))
                }
            }
            // 日期升序 + id 次级；农历解析失败条目无 date：排到尾部，不打断正常实例的日期序。
            out.sortWith(
                compareBy<MarkerInstance> { it.date == null }
                    .thenBy { it.date ?: "" }
                    .thenBy { it.id },
            )
            return out
        }

        /**
         * 农历日期串解析：`YYYY-MM-DD`（平月）或 `YYYY-闰M-DD`（闰月）。
         *
         * 注：marker_add 入参面当前只放行纯数字格式（无闰月位），「闰」前缀为
         * 数据模型向前兼容位——strictLeap / followRegular 的闰月语义以直接构造
         * [CalendarMarker] 的单测钉死。
         */
        fun parseLunarDate(raw: String): LunarDateRef? {
            val m = Regex("^(\\d{4})-(闰?)(\\d{1,2})-(\\d{1,2})$").matchEntire(raw.trim()) ?: return null
            return LunarDateRef(
                y = m.groupValues[1].toInt(),
                m = m.groupValues[3].toInt(),
                d = m.groupValues[4].toInt(),
                leap = m.groupValues[2] == "闰",
            )
        }

        /**
         * 农历标记周年展开（calendar.md「农历与纪念日引擎」leapPolicy 三策略）：
         *
         * - `ignoreLeap`（默认）：一律按**平月**对齐，无论当年有无同号闰月；
         * - `strictLeap`：标记本身创建于闰月时，仅在有该闰月的年份触发（平年不触发，
         *   **不自动落到平月**）；标记为平月时与平月标记一致；
         * - `followRegular`：闰月标记在无该闰月的年份自动对齐平月并标
         *   `approximate: true`（显式提示而非静默错算）。
         *
         * 不用「公历年 break」提前终止：农历年实例对应的公历日期随年份**不严格单调**
         * （闰月可回跳近一个月），逐农历年换算后按区间过滤。
         */
        private fun expandLunar(
            m: CalendarMarker,
            src: LunarDateRef,
            from: LocalDate,
            to: LocalDate,
            out: MutableList<MarkerInstance>,
        ) {
            var emitted = 0
            val lastLunarYear = to.year + 1 // 农历年尾实例可能落在公历 to+1 年初
            for (ly in src.y..lastLunarYear) {
                if (emitted >= MARKER_EXPANSION_CAP) break
                // 闰月策略分派：strictLeap/followRegular 只对「创建于闰月」的标记生效；
                // 平月源与 ignoreLeap 一律平月实例（calendar.md L181-183 语义）。
                var isLeapInst = false
                var approximate = false
                when {
                    m.leapPolicy == "strictLeap" && src.leap -> {
                        if (LunarMath.leapMonthOf(ly) != src.m) continue // 平年不触发
                        isLeapInst = true
                    }
                    m.leapPolicy == "followRegular" && src.leap -> {
                        val hasLeap = LunarMath.leapMonthOf(ly) == src.m
                        isLeapInst = hasLeap
                        approximate = !hasLeap // 平年回落平月，显式标 approximate
                    }
                    else -> isLeapInst = false // ignoreLeap 与一切平月源：取平月
                }
                val solar = try {
                    LunarMath.lunarToSolar(ly, src.m, src.d, isLeapInst)
                } catch (e: LunarMathException) {
                    // 该农历年此日不存在：跳过该年，不 clamp 伪造日期
                    //（与 ICS「无 31 日不触发」同一纪律）。
                    continue
                }
                if (solar.isBefore(from) || solar.isAfter(to)) continue
                emitted++
                val anniversary = ly - m.baseYear // 按农历年计满周年
                val ordinal = if (m.category == "birthday") ly - m.baseYear + 1 else null
                out.add(
                    MarkerInstance(
                        id = m.id,
                        title = m.title,
                        category = m.category,
                        date = DateMath.fmt(solar),
                        isLunar = true,
                        anniversaryCount = anniversary,
                        ordinalCount = ordinal,
                        daysRemaining = ChronoUnit.DAYS.between(from, solar).toInt(),
                        approximate = if (approximate) true else null,
                    ),
                )
            }
        }

        private fun instance(
            m: CalendarMarker,
            date: LocalDate,
            year: Int,
            approximate: Boolean,
            baseDate: LocalDate,
            ordinalCount: Int? = null,
        ): MarkerInstance {
            val anniversary = year - m.baseYear
            // approximate 仅在「平年 02-29 对齐」为 true 时出参；false 时整字段省略。
            return MarkerInstance(
                id = m.id,
                title = m.title,
                category = m.category,
                date = DateMath.fmt(date),
                anniversaryCount = anniversary,
                ordinalCount = ordinalCount,
                daysRemaining = ChronoUnit.DAYS.between(baseDate, date).toInt(),
                approximate = if (approximate) true else null,
            )
        }

        /**
         * 整月网格（恒定 42 格）。
         *
         * - 每格 `date` / `lunar`（农历角标：初一显月名 '八月'，其余显日 '十五'）/
         *   `solarTerm`（仅节气日出，如 '霜降'）/ `isWorkday` / `badge`
         *   （holiday | adjusted_workday | solar_term | none）/ `markerCount` /
         *   `isCurrentMonth`。
         * - badge 优先级：**调休补班 > 法定节假日 > 节气**（节假日对放假判断更关键，
         *   节气信息由 `solarTerm` 字段无损单列，不因 badge 单值丢失）。
         * - [firstDayOfWeek] 取 1（周一）~7（周日），决定矩阵列起始。
         */
        fun monthGrid(
            year: Int,
            month: Int,
            firstDayOfWeek: Int,
            holidays: HolidayProvider,
            expanded: List<MarkerInstance>,
        ): List<DayCell> {
            val first = LocalDate.of(year, month, 1)
            // ISO 周几（1=周一~7=周日）→ 以 firstDayOfWeek 为列 0 的偏移。
            val offset = (first.dayOfWeek.value - firstDayOfWeek + 7) % 7
            val start = first.minusDays(offset.toLong())

            val markerCounts = HashMap<String, Int>()
            for (e in expanded) {
                val d = e.date ?: continue
                markerCounts[d] = (markerCounts[d] ?: 0) + 1
            }

            val cells = ArrayList<DayCell>(42)
            for (i in 0 until 42) {
                val d = start.plusDays(i.toLong())
                val key = DateMath.fmt(d)
                val badgeSet = HashSet<String>()
                for (e in holidays.between(key, key)) {
                    if (e.date != key) continue
                    badgeSet.add(if (e.type == "workday") "adjusted_workday" else "holiday")
                }
                val lunar = LunarMath.describe(d)
                val term = lunar.solarTerm.ifEmpty { null }
                cells.add(
                    DayCell(
                        date = key,
                        lunar = lunar.label,
                        solarTerm = term,
                        isWorkday = DateMath.isWorkday(d, holidays),
                        badge = when {
                            badgeSet.contains("adjusted_workday") -> "adjusted_workday"
                            badgeSet.contains("holiday") -> "holiday"
                            term != null -> "solar_term"
                            else -> "none"
                        },
                        markerCount = markerCounts[key] ?: 0,
                        isCurrentMonth = d.monthValue == month && d.year == year,
                    ),
                )
            }
            return cells
        }
    }
}

/**
 * 默认节假日来源（工具层装配用）：空表，不编造官方放假 / 补班判断。
 * 实际由装配注入 ICS 驱动的 IcsHolidayProvider（阶段 1·模块 #6 移植）；
 * 内置 2026 表 [CnHolidayProvider.cnHolidayBundled] 仍可作可注入选项。
 */
val defaultHolidays: HolidayProvider = EmptyHolidayProvider()
