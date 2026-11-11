// 相对日期表达式解析（P2-③）：`calendar_resolve_date` 的消歧内核。
// 移植自 lib/tools/calendar/resolve_expression.dart。
//
// 契约（calendar.md「日期消歧与月网格」）：支持 `next_friday` / `today+3` /
// `q4_start` / `lunar:2026-08-15` / 节日别名（如 `mid_autumn`）等表达式，
// 内置别名表 + 农历引擎解析，**杜绝 LLM 自算幻觉**。
//
// **F1 纯函数纪律**：相对型表达式与不带年份的节日别名**必须有 baseDate**
// （实现内禁 now()，基准日由调用方显式注入）。
package com.goodhub.goodtools.core.calendar

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 表达式解析失败信号（code ∈ MISSING_ARGUMENT / INVALID_ARGUMENT，
 * 由工具层直接转结构化错误）。
 */
class ResolveException(
    val code: String,
    message: String,
    val suggestion: String? = null,
) : Exception(message)

/** 解析结果：公历日 + 人话说明（出参 description）。 */
data class ResolvedDate(val date: LocalDate, val description: String)

/** 表达式解析器。 */
object ResolveExpression {
    /** 农历节日别名表（key → 农历 月/日）。文档示例 `mid_autumn` 必须在列。 */
    private val lunarFestivals: Map<String, Pair<Int, Int>> = linkedMapOf(
        "spring_festival" to (1 to 1), // 春节
        "chinese_new_year" to (1 to 1), // 同上（英文名别名）
        "lantern_festival" to (1 to 15), // 元宵
        "dragon_boat" to (5 to 5), // 端午
        "double_seventh" to (7 to 7), // 七夕
        "mid_autumn" to (8 to 15), // 中秋
        "double_ninth" to (9 to 9), // 重阳
        "laba" to (12 to 8), // 腊八
    )

    /** 公历固定节日别名表（key → 月/日）。 */
    private val solarFestivals: Map<String, Pair<Int, Int>> = linkedMapOf(
        "new_year" to (1 to 1), // 元旦
        "women_day" to (3 to 8),
        "labour_day" to (5 to 1),
        "youth_day" to (5 to 4),
        "children_day" to (6 to 1),
        "teachers_day" to (9 to 10),
        "national_day" to (10 to 1),
    )

    /** 节气节日别名（公历浮动日，须查节气表）。 */
    private val solarTermFestivals = setOf("qingming")

    private val lunarRe = Regex("^lunar:(\\d{4})-(闰?)(\\d{1,2})-(\\d{1,2})$")
    private val todayRe = Regex("^today(?:([+-])(\\d+))?$")
    private val nextRe = Regex("^next_(monday|tuesday|wednesday|thursday|friday|saturday|sunday)$")
    private val qStartRe = Regex("^q([1-4])_start$")
    private val aliasRe = Regex("^([a-z_]+)(?::(\\d{4}))?$")
    private val weekdays = mapOf(
        "monday" to 1,
        "tuesday" to 2,
        "wednesday" to 3,
        "thursday" to 4,
        "friday" to 5,
        "saturday" to 6,
        "sunday" to 7,
    )

    /**
     * 解析表达式。
     *
     * [baseDate] 供相对型（today±N / next_* / q*_start）与不带年份的别名用；
     * 绝对型（`lunar:` / `别名:YYYY`）不依赖 baseDate。
     */
    fun resolve(raw: String?, baseDate: LocalDate? = null): ResolvedDate {
        if (raw == null || raw.isBlank()) {
            throw ResolveException("MISSING_ARGUMENT", "缺少必填参数 expression（日期表达式）")
        }
        val expr = raw.trim().lowercase()

        // ① lunar:YYYY-闰M-DD
        val lm = lunarRe.matchEntire(expr)
        if (lm != null) {
            val y = lm.groupValues[1].toInt()
            val isLeap = lm.groupValues[2] == "闰"
            val mo = lm.groupValues[3].toInt()
            val d = lm.groupValues[4].toInt()
            val solar = LunarMath.lunarToSolar(y, mo, d, isLeapMonth = isLeap)
            return ResolvedDate(
                date = solar,
                description = "农历 $y 年${if (isLeap) "闰" else ""}$mo 月 $d 日 → " +
                    "公历 ${DateFmt.fmt(solar)}",
            )
        }

        // ② today / today±N
        val tm = todayRe.matchEntire(expr)
        if (tm != null) {
            val base = requireBase(baseDate, expr)
            val sign = tm.groupValues[1]
            val n = if (sign.isEmpty()) 0 else if (sign == "-") -tm.groupValues[2].toInt() else tm.groupValues[2].toInt()
            val target = base.plusDays(n.toLong())
            val signText = when {
                n == 0 -> ""
                n > 0 -> "+ "
                else -> "− "
            }
            return ResolvedDate(
                date = target,
                description = "基准 ${DateFmt.fmt(base)} $signText${kotlin.math.abs(n)} 天 → ${DateFmt.fmt(target)}",
            )
        }

        // ③ next_<weekday>（严格「下一个」，不含当天）
        val nm = nextRe.matchEntire(expr)
        if (nm != null) {
            val base = requireBase(baseDate, expr)
            val wd = weekdays[nm.groupValues[1]]!!
            var diff = (wd - base.dayOfWeek.value) % 7
            if (diff == 0) diff = 7
            val target = base.plusDays(diff.toLong())
            return ResolvedDate(
                date = target,
                description = "基准 ${DateFmt.fmt(base)}（周${"一二三四五六日"[base.dayOfWeek.value - 1]}）" +
                    "之后的下一个${nm.groupValues[1]} → ${DateFmt.fmt(target)}",
            )
        }

        // ④ q1~q4_start（baseDate 所在年）
        val qm = qStartRe.matchEntire(expr)
        if (qm != null) {
            val base = requireBase(baseDate, expr)
            val startMonth = (qm.groupValues[1].toInt() - 1) * 3 + 1
            val target = LocalDate.of(base.year, startMonth, 1)
            return ResolvedDate(
                date = target,
                description = "${base.year} 年 Q${qm.groupValues[1]} 起始日 → ${DateFmt.fmt(target)}",
            )
        }

        // ⑤ 节日别名：`alias` 或 `alias:YYYY`（未知别名直接 INVALID_ARGUMENT，
        //    不落入「缺 baseDate」误报——先认名，再问基准）
        val aliasMatch = aliasRe.matchEntire(expr)
        if (aliasMatch != null) {
            val alias = aliasMatch.groupValues[1]
            if (alias !in lunarFestivals && alias !in solarFestivals && alias !in solarTermFestivals) {
                throw ResolveException(
                    "INVALID_ARGUMENT",
                    "未知节日别名：$alias",
                    suggestion = "农历节日：${lunarFestivals.keys.joinToString(" / ")}；" +
                        "公历节日：${solarFestivals.keys.joinToString(" / ")}；节气节日：qingming",
                )
            }
            val yearRaw = aliasMatch.groupValues[2]
            if (yearRaw.isNotEmpty()) {
                val y = yearRaw.toInt()
                if (y < 1900 || y > 2100) {
                    throw ResolveException(
                        "INVALID_ARGUMENT",
                        "节日别名的年份须在农历引擎支持范围 1900–2100：$y",
                    )
                }
            }
            val year = if (yearRaw.isNotEmpty()) yearRaw.toInt() else requireBase(baseDate, expr).year
            return resolveFestival(alias, year)
        }

        throw ResolveException(
            "INVALID_ARGUMENT",
            "无法识别的日期表达式：$raw",
            suggestion = "支持 today / today±N / next_<weekday> / q1~q4_start / " +
                "lunar:YYYY-MM-DD（闰月 lunar:YYYY-闰M-DD）/ 节日别名（可带 :YYYY）",
        )
    }

    private fun resolveFestival(alias: String, year: Int): ResolvedDate {
        val lunar = lunarFestivals[alias]
        if (lunar != null) {
            val (mo, d) = lunar
            val solar = LunarMath.lunarToSolar(year, mo, d)
            return ResolvedDate(
                date = solar,
                description = "节日别名 $alias（农历 $year 年$mo 月 $d 日）→ " +
                    "公历 ${DateFmt.fmt(solar)}",
            )
        }
        val solarFixed = solarFestivals[alias]
        if (solarFixed != null) {
            val (mo, d) = solarFixed
            val solar = LocalDate.of(year, mo, d)
            return ResolvedDate(
                date = solar,
                description = "节日别名 $alias（公历 $year-$mo-$d）",
            )
        }
        if (alias in solarTermFestivals) {
            // 节气节日：查该农历年的节气表（'清明' key 已在库源码钉死为中文）。
            val solar = LunarMath.jieQiTableOfYear(year)["清明"]
            if (solar == null) {
                // 库表异常属实现错误而非入参错误，fail-visible。
                throw ResolveException("INVALID_ARGUMENT", "节气表缺少清明（$year 年）")
            }
            return ResolvedDate(
                date = solar,
                description = "节气节日 $alias（$year 年清明）→ 公历 ${DateFmt.fmt(solar)}",
            )
        }
        // 不可达：调用方已先验别名（认名再问基准）。
        throw ResolveException("INVALID_ARGUMENT", "未知节日别名：$alias")
    }

    /** 相对表达式的基准日必须显式注入（F1：禁 now()，不静默取当天）。 */
    private fun requireBase(baseDate: LocalDate?, expr: String): LocalDate {
        if (baseDate == null) {
            throw ResolveException(
                "MISSING_ARGUMENT",
                "表达式 $expr 为相对型，必须显式传 baseDate（实现内禁用 now()）",
                suggestion = "baseDate 传 YYYY-MM-DD，或给表达式显式带年份（如 mid_autumn:2027）",
            )
        }
        return baseDate
    }
}

/** 独立日期格式化（避免反向依赖 DateMath 造成 tools 内互相纠缠）。 */
object DateFmt {
    fun fmt(d: LocalDate): String = DateMath.fmt(d)
}
