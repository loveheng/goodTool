// RFC 5545 ICS 解析与 RRULE 展开内核（P2-④ 步骤 A）。
// 移植自 lib/mcp/ics_parser.dart。
//
// 纯 JVM、零依赖（守无头架构红线；网络与缓存由上层适配层负责）。
//
// **时间模型（名义 UTC）**：Dart 侧以 `DateTime.utc` 存「名义 UTC」（Z 与 TZID/
// 浮动都不解析 IANA 规则）；Kotlin 侧对应用 **LocalDateTime**（无时区墙钟）——
// 逐成分比较与加减语义完全对齐，且不可能落进 JVM 默认时区。
// **禁**「按本机时区解析再转 UTC」——CN +8 时会把 02:00Z 变成前一天 18:00。
//
// **覆盖范围（calendar.md C1/C2 + 实现要点）**：
//   - 行展开（CRLF/LF + 续行）、组件边界（VCALENDAR / VEVENT / VALARM / VTIMEZONE）
//   - 属性参数（VALUE=DATE、TZID=…）、RFC 5545 文本转义反转义
//   - DTEND/DURATION 缺省规则（非全天无 DTEND = 点事件；全天 = 单日）
//   - RRULE：FREQ=DAILY/WEEKLY/MONTHLY/YEARLY + INTERVAL + COUNT + UNTIL +
//     BYMONTHDAY + BYMONTH + WEEKLY 的 BYDAY
//   - EXDATE 排除、RECURRENCE-ID override（替换）+ STATUS:CANCELLED（删除）
//   - **C1 防御**：单事件展开实例上限 [ICS_MAX_INSTANCES]（默认 365），超限截断
package com.goodhub.goodtools.core.ics

import java.time.LocalDate
import java.time.Duration
import java.time.LocalDateTime
import java.time.YearMonth

/** 单事件展开实例数上限（C1 防御，独立于查询区间）。 */
const val ICS_MAX_INSTANCES: Int = 365

/** 解析后的 VEVENT（原始形态；RRULE 未展开）。 */
data class IcsEvent(
    val uid: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val isAllDay: Boolean,
    val summary: String? = null,
    val description: String? = null,
    val location: String? = null,
    /** 原始 RRULE 串（已解折叠），null 表示单次事件。 */
    val rrule: String? = null,
    /** 排除实例（开始时刻，名义 UTC 值）。 */
    val exDates: List<LocalDateTime> = emptyList(),
    /** override 标记：非 null 表示这是覆盖某实例的 VEVENT（替换语义）。 */
    val recurrenceId: LocalDateTime? = null,
    val cancelled: Boolean = false,
)

/** 展开后的单个实例。 */
data class IcsInstance(
    val event: IcsEvent,
    val start: LocalDateTime,
    val end: LocalDateTime,
)

/** 解析结果（含警告，便于上层透出「有 N 条被跳过」而不静默丢弃）。 */
class IcsParseResult(val events: List<IcsEvent>, val warnings: List<String>)

/** RFC 5545 子集解析器。 */
object IcsParser {
    private val pureDateRe = Regex("^\\d{8}$")
    private val dateTimeRe = Regex("^(\\d{4})(\\d{2})(\\d{2})T(\\d{2})(\\d{2})(\\d{2})(Z?)$")

    /** 解析 ICS 文本。**不支持的 FREQ**（HOURLY/MINUTELY/SECONDLY）整条跳过并记 warning。 */
    fun parse(raw: String): IcsParseResult {
        val warnings = mutableListOf<String>()
        val events = mutableListOf<IcsEvent>()
        val lines = unfold(raw)

        var props: MutableMap<String, Prop>? = null // 当前 VEVENT 属性（null = 不在 VEVENT 内）
        for (line in lines) {
            if (line.isEmpty()) continue
            val upper = line.uppercase()
            if (upper.startsWith("BEGIN:VEVENT")) {
                props = mutableMapOf()
                continue
            }
            if (upper.startsWith("END:VEVENT")) {
                val cur = props
                if (cur != null) {
                    build(cur, warnings)?.let { events.add(it) }
                }
                props = null
                continue
            }
            val cur = props ?: continue // VEVENT 之外的组件（VTIMEZONE/VALARM 等）忽略
            val prop = Prop.parse(line) ?: continue
            if (prop.name == "EXDATE") {
                // 同名多次出现（多参数分组）累积到同一 Prop。
                val bucket = cur["_exdate"] ?: Prop("_exdate", mutableMapOf(), "")
                bucket.append(prop)
                cur["_exdate"] = bucket
            } else {
                cur[prop.name] = prop // 同名后者覆盖（RFC 允许，后写胜）
            }
        }
        return IcsParseResult(events, warnings)
    }

    /** 行展开：RFC 5545 规定以 CRLF 或 LF 折行，续行以空格/制表符开头。 */
    private fun unfold(raw: String): List<String> {
        val out = mutableListOf<String>()
        for (line in raw.split(Regex("\r\n|\r|\n"))) {
            if (line.isEmpty()) continue
            if ((line.startsWith(" ") || line.startsWith("\t")) && out.isNotEmpty()) {
                out[out.size - 1] = out[out.size - 1] + line.substring(1)
            } else {
                out.add(line)
            }
        }
        return out
    }

    private fun unescape(value: String): String = value
        .replace("\\n", "\n")
        .replace("\\N", "\n")
        .replace("\\,", ",")
        .replace("\\;", ";")
        .replace("\\\\", "\\")

    private fun build(props: Map<String, Prop>, warnings: MutableList<String>): IcsEvent? {
        val startProp = props["DTSTART"]
        val uidProp = props["UID"]
        if (startProp == null || uidProp == null) {
            warnings.add("VEVENT 缺少 UID 或 DTSTART，跳过")
            return null
        }
        val start = parseDate(startProp)
        if (start == null) {
            warnings.add("DTSTART 无法解析：${startProp.value}")
            return null
        }

        val endProp = props["DTEND"]
        val end = if (endProp == null) defaultEnd(start, startProp) else parseDate(endProp)

        val isAllDay = (startProp.params["VALUE"] ?: "").uppercase() == "DATE" ||
            pureDateRe.containsMatchIn(startProp.value.trim())

        val ridProp = props["RECURRENCE-ID"]
        val recurrenceId = ridProp?.let { parseDate(it) }

        val exDates = mutableListOf<LocalDateTime>()
        props["_exdate"]?.let { exProp ->
            for (part in exProp.allValues) {
                parseDate(Prop("", mutableMapOf(), part.trim()))?.let { exDates.add(it) }
            }
        }

        val rrule = props["RRULE"]?.value?.trim()
        val rruleUpper = rrule?.uppercase()
        val unsupportedFreq = rruleUpper != null && (
            rruleUpper.contains("FREQ=HOURLY") ||
                rruleUpper.contains("FREQ=MINUTELY") ||
                rruleUpper.contains("FREQ=SECONDLY")
            )
        if (unsupportedFreq) {
            warnings.add("不支持的 FREQ（HOURLY/MINUTELY/SECONDLY），事件按单次处理：$rrule")
            // 注意：此分支（对齐 Dart 原实现）不携带 exDates——单次事件无实例可排除。
            return IcsEvent(
                uid = uidProp.value.trim(),
                start = start,
                end = end ?: defaultEnd(start, startProp),
                isAllDay = isAllDay,
                summary = text(props["SUMMARY"]),
                description = text(props["DESCRIPTION"]),
                location = text(props["LOCATION"]),
                recurrenceId = recurrenceId,
                cancelled = (props["STATUS"]?.value?.trim()?.uppercase() ?: "") == "CANCELLED",
            )
        }

        return IcsEvent(
            uid = uidProp.value.trim(),
            start = start,
            end = end ?: defaultEnd(start, startProp),
            isAllDay = isAllDay,
            summary = text(props["SUMMARY"]),
            description = text(props["DESCRIPTION"]),
            location = text(props["LOCATION"]),
            rrule = rrule,
            exDates = exDates,
            recurrenceId = recurrenceId,
            cancelled = (props["STATUS"]?.value?.trim()?.uppercase() ?: "") == "CANCELLED",
        )
    }

    private fun text(p: Prop?): String? = p?.let { unescape(it.value.trim()) }

    /** RFC 5545：DTEND 缺省时 DTSTART 的值决定（非全天点事件 = 0 时长；全天 = 1 天）。 */
    private fun defaultEnd(start: LocalDateTime, startProp: Prop): LocalDateTime {
        val allDay = (startProp.params["VALUE"] ?: "").uppercase() == "DATE" ||
            pureDateRe.containsMatchIn(startProp.value.trim())
        return if (allDay) start.plusDays(1) else start
    }

    /**
     * 解析 ICS 日期/时间：`Z` → 名义 UTC；日期（8 位）→ 名义 UTC 00:00；浮动 → 名义 UTC。
     * 非法成分（如 13 月）返回 null（Dart 侧 DateTime 会静默滚动，此处 fail-visible：
     * 上层记 warning 跳过该事件，不静默算错日期）。
     */
    private fun parseDate(prop: Prop): LocalDateTime? {
        val raw = prop.value.trim()
        if (pureDateRe.matches(raw)) {
            return try {
                LocalDate.of(
                    raw.substring(0, 4).toInt(),
                    raw.substring(4, 6).toInt(),
                    raw.substring(6, 8).toInt(),
                ).atStartOfDay()
            } catch (e: Exception) {
                null
            }
        }
        val m = dateTimeRe.matchEntire(raw) ?: return null
        return try {
            LocalDateTime.of(
                m.groupValues[1].toInt(),
                m.groupValues[2].toInt(),
                m.groupValues[3].toInt(),
                m.groupValues[4].toInt(),
                m.groupValues[5].toInt(),
                m.groupValues[6].toInt(),
            )
        } catch (e: Exception) {
            null
        }
    }
}

/** 一行属性：`NAME;PARAM=V;PARAM2=V2:value`。 */
internal class Prop(
    val name: String,
    val params: MutableMap<String, String>,
    val value: String,
) {
    /** EXDATE 多值累积（同一属性名多次出现 / 逗号多值）。 */
    private val extra = mutableListOf<String>()

    val allValues: List<String>
        get() = value.split(",") + extra

    fun append(other: Prop) {
        extra.addAll(other.value.split(","))
    }

    companion object {
        fun parse(line: String): Prop? {
            val colon = indexOfUnquoted(line, ':')
            if (colon < 0) return null
            val left = line.substring(0, colon)
            val value = line.substring(colon + 1)
            val semi = indexOfUnquoted(left, ';')
            val name: String
            val paramsPart: String
            if (semi < 0) {
                name = left
                paramsPart = ""
            } else {
                name = left.substring(0, semi)
                paramsPart = left.substring(semi + 1)
            }
            if (name.isBlank()) return null
            val params = mutableMapOf<String, String>()
            for (part in splitUnquoted(paramsPart, ';')) {
                val eq = part.indexOf('=')
                if (eq > 0) {
                    params[part.substring(0, eq).trim().uppercase()] =
                        part.substring(eq + 1).trim()
                }
            }
            return Prop(name.trim().uppercase(), params, value)
        }

        private fun indexOfUnquoted(s: String, ch: Char): Int {
            var quoted = false
            for (i in s.indices) {
                val c = s[i]
                if (c == '"') quoted = !quoted
                if (!quoted && c == ch) return i
            }
            return -1
        }

        private fun splitUnquoted(s: String, ch: Char): List<String> {
            val out = mutableListOf<String>()
            var quoted = false
            var start = 0
            for (i in s.indices) {
                val c = s[i]
                if (c == '"') quoted = !quoted
                if (!quoted && c == ch) {
                    out.add(s.substring(start, i))
                    start = i + 1
                }
            }
            out.add(s.substring(start))
            return out
        }
    }
}

/** RRULE 展开：把 RRULE + EXDATE + override 展开成区间内的实例列表。 */
object IcsExpander {
    /**
     * 展开 [events] 到区间 `[from, to)`（名义 UTC）。
     *
     * [maxInstances] 为单事件实例上限（C1）。返回按 `start → uid` 固定排序（D1）。
     */
    fun expand(
        events: List<IcsEvent>,
        from: LocalDateTime,
        to: LocalDateTime,
        maxInstances: Int = ICS_MAX_INSTANCES,
    ): List<IcsInstance> {
        val out = mutableListOf<IcsInstance>()

        // override：按 uid + recurrenceId 索引（替换语义，非追加 —— C2）。
        val overrides = HashMap<String, MutableMap<LocalDateTime, IcsEvent>>()
        for (e in events) {
            val rid = e.recurrenceId ?: continue
            overrides.getOrPut(e.uid) { mutableMapOf() }[rid] = e
        }

        for (e in events) {
            if (e.recurrenceId != null) continue // override 不进基础序列
            if (e.cancelled && e.rrule == null) continue // 单次且取消

            val perUid = overrides[e.uid] ?: emptyMap()
            var emitted = 0
            for (start in occurrences(e, from, to, maxInstances)) {
                if (emitted >= maxInstances) break // C1 截断
                emitted++

                // C2：override 替换 / 删除优先于 EXDATE 与基础实例
                val override = perUid[start]
                if (override != null) {
                    if (!override.cancelled && intersects(override.start, override.end, from, to)) {
                        out.add(IcsInstance(override, override.start, override.end))
                    }
                    continue
                }
                if (e.exDates.contains(start)) continue // C2：EXDATE 排除单实例

                val end = start.plus(Duration.between(e.start, e.end))
                if (!intersects(start, end, from, to)) continue
                out.add(IcsInstance(e, start, end))
            }
        }

        out.sortWith(compareBy({ it.start }, { it.event.uid }))
        return out
    }

    /** 生成事件在 `[from, to)` 内的开始时刻（无 RRULE → 单次；有则按规则展开）。 */
    private fun occurrences(
        e: IcsEvent,
        from: LocalDateTime,
        to: LocalDateTime,
        maxInstances: Int,
    ): Sequence<LocalDateTime> = sequence {
        val rrule = e.rrule
        if (rrule == null || rrule.isBlank()) {
            if (intersects(e.start, e.end, from, to)) yield(e.start)
            return@sequence
        }
        val rule = Rrule.parse(rrule)
        if (rule == null) {
            if (intersects(e.start, e.end, from, to)) yield(e.start)
            return@sequence
        }

        var cursor = LocalDateTime.of(e.start.year, e.start.monthValue, e.start.dayOfMonth, 0, 0)
        var count = 0
        var guard = 0
        // 区间外 guard：最多迭代 maxInstances * 8 次（含区间外轨迹），防病态规则死循环。
        val guardMax = maxInstances * 8
        while (guard++ < guardMax) {
            val until = rule.until
            if (until != null && cursor.isAfter(until)) return@sequence
            val cnt = rule.count
            if (cnt != null && count >= cnt) return@sequence
            if (cursor.isAfter(to)) return@sequence

            if (rule.matches(cursor, e)) {
                // cursor 日期零点 + 事件起始当日时刻（等价 Dart cursor.add(start - start0)）。
                val start = cursor.toLocalDate().atTime(e.start.toLocalTime())
                count++
                if (!start.isBefore(from) && start.isBefore(to)) yield(start)
                if (cnt != null && count >= cnt) return@sequence
            }

            when (rule.freq) {
                "DAILY" -> cursor = cursor.plusDays(rule.interval.toLong())
                "WEEKLY" -> {
                    val days = rule.byDay
                    cursor = if (days == null || days.isEmpty()) {
                        cursor.plusDays(7L * rule.interval)
                    } else {
                        nextByDay(cursor, days, rule)
                    }
                }
                "MONTHLY" -> cursor = addMonths(cursor, rule.interval, dayOf(e, rule))
                "YEARLY" -> cursor = addMonths(cursor, 12 * rule.interval, dayOf(e, rule))
                else -> return@sequence
            }
        }
    }

    /** 月/年步进的目标「日」：BYMONTHDAY 首个值优先，否则取事件起始日。 */
    private fun dayOf(event: IcsEvent, rule: Rrule): Int =
        rule.byMonthDay?.first() ?: event.start.dayOfMonth

    private fun nextByDay(cursor: LocalDateTime, days: List<Int>, rule: Rrule): LocalDateTime {
        // 本周内下一个 BYDAY；没有则跳到下周首个 BYDAY。
        for (d in 1..7) {
            val next = cursor.plusDays(d.toLong())
            if (days.contains(next.dayOfWeek.value)) return next
        }
        return cursor.plusDays(7L * rule.interval)
    }

    /** 月末 clamp（1/31 + 1 月 → 2/28）。 */
    private fun addMonths(cursor: LocalDateTime, months: Int, day: Int): LocalDateTime {
        val total = cursor.monthValue - 1 + months
        // Dart ~/ 是 floor 除法、% 是欧几里得模——负 total 时必须 floorDiv/floorMod。
        val y = cursor.year + Math.floorDiv(total, 12)
        val mo = Math.floorMod(total, 12) + 1
        val last = YearMonth.of(y, mo).lengthOfMonth()
        return LocalDateTime.of(y, mo, minOf(day, last), 0, 0)
    }

    private fun intersects(
        start: LocalDateTime,
        end: LocalDateTime,
        from: LocalDateTime,
        to: LocalDateTime,
    ): Boolean = start.isBefore(to) && end.isAfter(from)
}

/** RRULE 的最小可用子集。 */
internal class Rrule(
    val freq: String,
    val interval: Int,
    val count: Int?,
    val until: LocalDateTime?,
    val byMonthDay: List<Int>?,
    val byMonth: List<Int>?,
    /** ISO 周几：1=周一 … 7=周日 */
    val byDay: List<Int>?,
) {
    companion object {
        private fun re(p: String) = Regex(p, RegexOption.IGNORE_CASE)

        fun parse(raw: String): Rrule? {
            val freq = re("FREQ=([A-Z]+)").find(raw)?.groupValues?.getOrNull(1)?.uppercase()
            if (freq == null || freq !in setOf("DAILY", "WEEKLY", "MONTHLY", "YEARLY")) {
                return null
            }
            var interval = 1
            re("INTERVAL=(\\d+)").find(raw)?.let {
                interval = (it.groupValues[1].toIntOrNull() ?: 1).coerceAtLeast(1)
            }
            val byMonth = re("BYMONTH=(\\d+(?:,\\d+)*)").find(raw)
                ?.groupValues?.getOrNull(1)
                ?.split(",")?.mapNotNull { it.toIntOrNull() }
            val byMonthDay = re("BYMONTHDAY=(-?\\d+(?:,-?\\d+)*)").find(raw)
                ?.groupValues?.getOrNull(1)
                ?.split(",")?.mapNotNull { it.toIntOrNull() }
            val byDay = re("BYDAY=([A-Z,0-9]+)").find(raw)
                ?.groupValues?.getOrNull(1)
                ?.uppercase()?.split(",")?.map { isoWeekday(it) }?.mapNotNull { it }
            return Rrule(
                freq = freq,
                interval = interval,
                count = re("COUNT=(\\d+)").find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull(),
                until = parseUntil(raw),
                byMonthDay = byMonthDay,
                byMonth = byMonth,
                byDay = byDay,
            )
        }

        private fun parseUntil(raw: String): LocalDateTime? {
            val v = re("UNTIL=(\\d{8}(?:T\\d{6}Z?)?)").find(raw)?.groupValues?.getOrNull(1)
                ?: return null
            return try {
                if (v.length == 8) {
                    LocalDate.of(
                        v.substring(0, 4).toInt(),
                        v.substring(4, 6).toInt(),
                        v.substring(6, 8).toInt(),
                    ).atStartOfDay()
                } else {
                    val t = Regex("^(\\d{4})(\\d{2})(\\d{2})T(\\d{2})(\\d{2})(\\d{2})(Z?)$")
                        .matchEntire(v) ?: return null
                    // 同 parseDate：一律名义 UTC 存储。
                    LocalDateTime.of(
                        t.groupValues[1].toInt(),
                        t.groupValues[2].toInt(),
                        t.groupValues[3].toInt(),
                        t.groupValues[4].toInt(),
                        t.groupValues[5].toInt(),
                        t.groupValues[6].toInt(),
                    )
                }
            } catch (e: Exception) {
                null
            }
        }

        private fun isoWeekday(s: String): Int? = when (s) {
            "MO" -> 1
            "TU" -> 2
            "WE" -> 3
            "TH" -> 4
            "FR" -> 5
            "SA" -> 6
            "SU" -> 7
            else -> null
        }
    }

    /**
     * 该 cursor 日是否命中：**按 FREQ 分流**——BYMONTHDAY 只对 MONTHLY/YEARLY
     * 生效；BYDAY 对 WEEKLY 生效；DAILY 不做日过滤（否则每天规则会被月日过滤成
     * 每月一天，RRULE 语义错误）。
     */
    fun matches(cursor: LocalDateTime, event: IcsEvent): Boolean {
        val bm = byMonth
        if (bm != null && bm.isNotEmpty() && !bm.contains(cursor.monthValue)) {
            return false
        }
        return when (freq) {
            "WEEKLY" -> byDay == null || byDay.isEmpty() || byDay.contains(cursor.dayOfWeek.value)
            "MONTHLY", "YEARLY" ->
                (byMonthDay ?: listOf(event.start.dayOfMonth)).contains(cursor.dayOfMonth)
            else -> true // DAILY
        }
    }
}
